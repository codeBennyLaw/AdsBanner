package com.adsbanner.clean.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkInstallerFileTest {
    @Test fun cleanupRecognizesUpdateFilesButLeavesUnrelatedFiles() {
        assertTrue(ApkInstaller.isDownloadFile("AdsBanner-3.2.4.apk"))
        assertTrue(ApkInstaller.isDownloadFile("release-427.part.apk"))
        assertFalse(ApkInstaller.isDownloadFile("backup.apk"))
        assertFalse(ApkInstaller.isDownloadFile("AdsBanner-backup.apk"))
        assertFalse(ApkInstaller.isDownloadFile("AdsBanner-3.2.4.apk.sha256"))
    }
}
