package com.adsbanner.clean.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.widget.TextView
import android.widget.Toast
import com.adsbanner.clean.BuildConfig
import com.adsbanner.clean.R
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.Markwon
import io.noties.markwon.MarkwonConfiguration
import io.noties.markwon.core.MarkwonTheme
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TableAwareMovementMethod
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.ext.tables.TableTheme
import io.noties.markwon.ext.tasklist.TaskListPlugin
import io.noties.markwon.image.DefaultDownScalingMediaDecoder
import io.noties.markwon.image.ImagesPlugin
import io.noties.markwon.image.destination.ImageDestinationProcessor
import io.noties.markwon.linkify.LinkifyPlugin
import org.json.JSONArray
import java.io.File
import java.net.URI
import java.time.Instant
import kotlin.math.roundToInt

/**
 * 提供应用内更新、历史日志及更新说明渲染。
 */
object ReleaseUpdates {

    private const val OWNER = "codeBennyLaw"
    private const val REPO = "AdsBanner"

    const val REPOSITORY_URL = "https://github.com/$OWNER/$REPO"

    internal val http = ReleaseHttp()
    internal val catalog = ReleaseCatalog(http)
    @Volatile private var diskCache: ReleaseNotesDiskCache? = null

    private val notesRepository = ReleaseNotesRepository(SystemClock::elapsedRealtime,
        fetch = { page, etag ->
            val response = http.text("$REPOSITORY_API/releases?per_page=${ReleaseNotesRepository.PAGE_SIZE}&page=$page", etag)
            ReleaseNotesRepository.Response(response.body?.let { parseNotes(it, page) }, response.etag, response.notModified)
        }, restore = { diskCache?.read().orEmpty() }, persist = { diskCache?.write(it) })

    private const val REPOSITORY_API = "https://api.github.com/repos/$OWNER/$REPO"

    fun init(context: Context) {
        diskCache = ReleaseNotesDiskCache(File(context.cacheDir, "release-notes-v1.json"))
        Thread({ notesRepository.cached(1) }, "AdsBanner-release-cache").apply { isDaemon = true }.start()
    }

    internal fun cachedReleaseNotes(page: Int = 1) = notesRepository.cached(page)

    /** Blocking; the dialog requests subsequent pages only while it remains open. */
    internal fun releaseNotes(page: Int = 1): ReleaseNotesRepository.NotesPage {
        return notesRepository.load(page)
    }

    private fun parseNotes(body: String, page: Int): ReleaseNotesRepository.NotesPage {
        val releases = JSONArray(body)
        val notes = buildList {
            for (index in 0 until releases.length()) {
                val release = releases.optJSONObject(index) ?: continue
                if (release.optBoolean("draft")) continue
                val version = release.optString("tag_name").ifBlank { release.optString("name") }
                if (version.isBlank()) continue
                add(ReleaseNotesRepository.ReleaseNote(version, release.optString("body"), release.optLong("id"),
                    runCatching { Instant.parse(release.optString("published_at")) }.getOrNull()))
            }
        }
        // Use the raw page size: filtered drafts must not hide older published releases.
        return ReleaseNotesRepository.NotesPage(notes,
            if (releases.length() == ReleaseNotesRepository.PAGE_SIZE) page + 1 else null)
    }

    /** 阻塞请求，必须放在工作线程调用 */
    internal fun check(context: Context, currentVersion: String): ReleaseCatalog.Result {
        if (BuildConfig.DEBUG) return ReleaseCatalog.Result.Failed("调试版不支持应用内更新")
        return catalog.check(currentVersion, UpdateNetwork.preferredSource(context, http))
    }

    /** Shared complete Markdown for update prompts and history; retain the view's themed context only. */
    fun renderMarkdown(context: Context, target: TextView, markdown: String, forReleaseHistory: Boolean = false) {
        val accent = context.getColor(R.color.brand)
        val line = context.getColor(R.color.divider)
        val metrics = context.resources.displayMetrics
        val instance = Markwon.builder(context)
            .usePlugin(StrikethroughPlugin.create())
            .usePlugin(TablePlugin.create(TableTheme.buildWithDefaults(context)
                .tableBorderColor(line).tableHeaderRowBackgroundColor(line)
                .tableCellPadding((metrics.density * 6).toInt()).build()))
            .usePlugin(TaskListPlugin.create(context))
            .usePlugin(LinkifyPlugin.create())
            .usePlugin(ImagesPlugin.create { plugin ->
                plugin.defaultMediaDecoder(DefaultDownScalingMediaDecoder.create(context.resources,
                    metrics.widthPixels, metrics.heightPixels))
            })
            .usePlugin(object : AbstractMarkwonPlugin() {
                override fun configureTheme(builder: MarkwonTheme.Builder) {
                    builder.linkColor(accent).blockQuoteColor(accent)
                        .codeBackgroundColor(line).codeBlockBackgroundColor(line)
                        .headingTextSizeMultipliers(floatArrayOf(1.5f, 1.3f, 1.15f, 1.1f, 1f, 1f))
                    if (forReleaseHistory) {
                        builder.headingTextSizeMultipliers(floatArrayOf(1.35f, 1.25f, 1.125f, 1.0625f, 1f, 1f))
                            .headingBreakHeight(0)
                            .blockMargin((metrics.density * 20).roundToInt())
                            .bulletWidth((metrics.density * 5).roundToInt())
                            .listItemColor(accent)
                    }
                }

                override fun configureConfiguration(builder: MarkwonConfiguration.Builder) {
                    builder.linkResolver { view, destination ->
                        val link = resolveLink(destination) ?: return@linkResolver
                        runCatching { view.context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
                            .onFailure { Toast.makeText(view.context, "暂时无法打开链接", Toast.LENGTH_SHORT).show() }
                    }
                    builder.imageDestinationProcessor(object : ImageDestinationProcessor() {
                        override fun process(destination: String): String {
                            if (destination.startsWith("data:image/")) return destination
                            return resolveLink(destination)?.takeIf {
                                it.startsWith("https://") || it.startsWith("http://")
                            }.orEmpty()
                        }
                    })
                }
            })
            .build()
        target.movementMethod = TableAwareMovementMethod.create()
        target.setLinkTextColor(accent)
        instance.setMarkdown(
            target,
            markdown.ifBlank { "该版本没有填写更新说明。" }
        )
    }

    private fun resolveLink(destination: String): String? = runCatching {
        URI("$REPOSITORY_URL/").resolve(destination).takeIf {
            it.scheme?.lowercase() in setOf("https", "http", "mailto")
        }?.toString()
    }.getOrNull()
}
