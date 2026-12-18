package com.mytv.net

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * YouTube slows down (throttles) a single long download after its first burst, which shows up as the picture freezing
 * every few seconds. Asking for the file in 8 MB pieces with the "range" parameter, the way the YouTube site does,
 * keeps the full speed. Streams whose address has no known size (no "clen") are read normally.
 */
@UnstableApi
class ChunkedDataSource(private val factoryFor: (Uri) -> DataSource.Factory) : DataSource {
    private var up: DataSource? = null
    private var spec: DataSpec? = null
    private var pos = 0L
    private var end = 0L
    private var chunkEnd = 0L
    private var chunkStart = 0L
    private var chunked = false

    override fun addTransferListener(transferListener: TransferListener) {}

    override fun open(dataSpec: DataSpec): Long {
        close()
        spec = dataSpec
        val clen = dataSpec.uri.getQueryParameter("clen")?.toLongOrNull()
        if (clen == null || clen <= 0L) {
            chunked = false
            val d = factoryFor(dataSpec.uri).createDataSource()
            up = d
            return d.open(dataSpec)
        }
        chunked = true
        pos = dataSpec.position
        end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) clen else minOf(clen, pos + dataSpec.length)
        chunkEnd = pos
        return end - pos
    }

    private fun openChunk() {
        up?.close()
        val to = minOf(pos + CHUNK, end)
        val u: Uri = spec!!.uri.buildUpon().appendQueryParameter("range", "$pos-${to - 1}").build()
        val d = factoryFor(spec!!.uri).createDataSource()
        d.open(spec!!.buildUpon().setUri(u).setPosition(0).setLength(C.LENGTH_UNSET.toLong()).build())
        up = d
        chunkStart = pos
        chunkEnd = to
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (!chunked) return up!!.read(buffer, offset, length)
        if (length == 0) return 0
        if (pos >= end) return C.RESULT_END_OF_INPUT
        if (up == null || pos >= chunkEnd) openChunk()
        val n = up!!.read(buffer, offset, minOf(length.toLong(), chunkEnd - pos).toInt())
        if (n == C.RESULT_END_OF_INPUT) {
            // the server ended this piece early: ask for the rest as a new piece
            if (pos >= end || pos == chunkStart) return C.RESULT_END_OF_INPUT   // nothing new came back: really the end
            chunkEnd = pos
            return read(buffer, offset, length)
        }
        pos += n
        return n
    }

    override fun getUri(): Uri? = spec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = up?.responseHeaders ?: emptyMap()

    override fun close() {
        try { up?.close() } catch (e: Exception) { }
        up = null
    }

    class Factory(private val inner: (Uri) -> DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = ChunkedDataSource(inner)
    }

    private companion object { const val CHUNK = 8L * 1024 * 1024 }
}
