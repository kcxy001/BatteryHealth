package com.abanana.abattery.data.backup

/** The same format/resource limits apply before export publication and during import. */
internal data class BackupLimits(
    val maxCompressedBytes: Long = 1_073_741_824L,
    val maxExpandedBytes: Long = 2_147_483_648L,
    val maxRowChars: Int = 1_048_576,
    val maxRecordsPerTable: Long = 20_000_000L,
    val maxJsonBytes: Int = 1_000_000,
) {
    init {
        require(maxCompressedBytes>0 && maxExpandedBytes>0 && maxRowChars>0 && maxRecordsPerTable>0 && maxJsonBytes>0)
    }
    companion object { val DEFAULT=BackupLimits() }
}

/** Small configurable counters make boundary regressions testable without gigabyte files. */
internal class BackupQuotaCounter(private val limits:BackupLimits=BackupLimits.DEFAULT) {
    var expandedBytes: Long = 0
        private set
    var compressedBytes: Long = 0
        private set
    private var tableRecords=0L

    fun beginTable() {tableRecords=0}
    fun encodeRow(json:String):ByteArray {
        if(json.length>limits.maxRowChars) throw BackupException("backup_row_too_large")
        if(tableRecords>=limits.maxRecordsPerTable) throw BackupException("backup_too_many_records")
        val bytes=json.toByteArray(Charsets.UTF_8)
        addExpanded(bytes.size.toLong()+1) // JSONL has one explicit LF, independent of platform.
        tableRecords++
        return bytes
    }
    fun metadata(bytes:ByteArray) {
        if(bytes.size>limits.maxJsonBytes) throw BackupException("backup_too_large")
        addExpanded(bytes.size.toLong())
    }
    fun addExpanded(bytes:Long) {
        require(bytes>=0)
        if(bytes>limits.maxExpandedBytes-expandedBytes) throw BackupException("backup_too_large")
        expandedBytes+=bytes
    }
    fun addCompressed(bytes:Long) {
        require(bytes>=0)
        if(bytes>limits.maxCompressedBytes-compressedBytes) throw BackupException("backup_too_large")
        compressedBytes+=bytes
    }
    /** Includes the ZIP central directory and footer after the writer has closed. */
    fun checkCompressedSize(actualBytes:Long) {
        if(actualBytes<0 || actualBytes>limits.maxCompressedBytes) throw BackupException("backup_too_large")
    }
}
