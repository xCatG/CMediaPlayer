package com.cattailsw.mediaplayer

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.share.File
import java.io.EOFException

@OptIn(UnstableApi::class)
internal class SmbDataSource(private val access: SmbAccess, private val path: String) : BaseDataSource(true) {
    private var link: SmbLink? = null
    private var file: File? = null
    private var opened: Uri? = null
    private val block = ByteArray(256 * 1024)
    private var cursor = 0
    private var limit = 0
    private var position = 0L
    private var remaining = 0L

    override fun getUri(): Uri? = opened

    override fun open(dataSpec: DataSpec): Long {
        check(link == null)
        transferInitializing(dataSpec)
        val next = SmbLink(access)
        link = next
        try {
            val handle = next.connect().openFile(path, setOf(AccessMask.GENERIC_READ), null,
                SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, setOf(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE))
            file = handle
            position = dataSpec.position
            val available = handle.length - position
            if (available < 0) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
            val requested = if (dataSpec.length == C.LENGTH_UNSET.toLong()) available else dataSpec.length
            remaining = minOf(available, requested)
            cursor = 0
            limit = 0
            opened = dataSpec.uri
            transferStarted(dataSpec)
            return requested
        } catch (error: Exception) {
            close()
            if (error is DataSourceException) throw error
            throw smbFailure(error)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        if (cursor == limit) {
            val request = minOf(block.size.toLong(), remaining).toInt()
            limit = try {
                checkNotNull(file).read(block, position, 0, request)
            } catch (error: Exception) {
                throw smbFailure(error)
            }
            if (limit <= 0) throw EOFException("The shared file ended early.")
            cursor = 0
        }
        val n = minOf(length, limit - cursor)
        block.copyInto(buffer, offset, cursor, cursor + n)
        cursor += n
        position += n
        remaining -= n
        bytesTransferred(n)
        return n
    }

    override fun close() {
        try { file?.close() } catch (_: Exception) { /* Always release the owning socket. */ }
        file = null
        link?.close()
        link = null
        remaining = 0L
        if (opened != null) {
            opened = null
            transferEnded()
        }
    }
}
