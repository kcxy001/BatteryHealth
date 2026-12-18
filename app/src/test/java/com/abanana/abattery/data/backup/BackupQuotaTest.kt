package com.abanana.abattery.data.backup

import org.junit.Assert.*
import org.junit.Test

class BackupQuotaTest {
    private fun reject(code:String, operation:()->Unit) {
        try {operation();fail("Expected $code")} catch(error:BackupException) {assertEquals(code,error.code)}
    }
    @Test fun expandedLimitCountsUtf8AndJsonLineFeedExactly() {
        val quota=BackupQuotaCounter(BackupLimits(maxExpandedBytes=6))
        val bytes=quota.encodeRow("\"中\"")
        assertEquals(5,bytes.size);assertEquals(6L,quota.expandedBytes)
        reject("backup_too_large") {quota.addExpanded(1)}
        assertEquals(6L,quota.expandedBytes)
    }
    @Test fun rowLimitRejectsBeforeConsumingQuota() {
        val quota=BackupQuotaCounter(BackupLimits(maxRowChars=2))
        quota.encodeRow("{}")
        reject("backup_row_too_large") {quota.encodeRow("{x}")}
        assertEquals(3L,quota.expandedBytes)
    }
    @Test fun recordLimitIsPerTableAndSharedExpandedLimitRemainsGlobal() {
        val quota=BackupQuotaCounter(BackupLimits(maxRecordsPerTable=1,maxExpandedBytes=6))
        quota.beginTable();quota.encodeRow("{}")
        reject("backup_too_many_records") {quota.encodeRow("{}")}
        quota.beginTable();quota.encodeRow("{}")
        assertEquals(6L,quota.expandedBytes)
        quota.beginTable()
        reject("backup_too_large") {quota.encodeRow("{}")}
    }
    @Test fun compressedLimitIncludesDirectoryAndFinalActualLength() {
        val quota=BackupQuotaCounter(BackupLimits(maxCompressedBytes=10))
        quota.addCompressed(8);quota.addCompressed(2)
        quota.checkCompressedSize(10)
        reject("backup_too_large") {quota.addCompressed(1)}
        reject("backup_too_large") {quota.checkCompressedSize(11)}
        assertEquals(10L,quota.compressedBytes)
    }
    @Test fun metadataHasItsOwnBoundAndContributesToTotalExpandedBytes() {
        val quota=BackupQuotaCounter(BackupLimits(maxJsonBytes=4,maxExpandedBytes=5))
        quota.metadata(ByteArray(4))
        reject("backup_too_large") {quota.metadata(ByteArray(2))}
        reject("backup_too_large") {quota.metadata(ByteArray(5))}
        assertEquals(4L,quota.expandedBytes)
    }
}
