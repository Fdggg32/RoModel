package com.logosforgestudios.romodel.engine.io

import java.io.FilterInputStream
import java.io.InputStream
import java.io.StringReader
import java.nio.ByteBuffer
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource
import org.xmlpull.v1.XmlPullParser

/** Enforce actual bytes consumed, even for providers without a declared length. */
internal object ImportLimits {
    const val MODEL_BYTES = 24 * 1024 * 1024
    const val MAX_VERTICES = 300_000
    const val MAX_TRIANGLES = 300_000
    const val TOO_LARGE = "حجم الملف أو عدد عناصره يتجاوز حد الاستيراد"

    fun bounded(source: InputStream, limit: Int): InputStream = object : FilterInputStream(source) {
        private var remaining = limit
        override fun read(): Int {
            val value = super.read()
            if (value >= 0) require(--remaining >= 0) { TOO_LARGE }
            return value
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val count = super.read(buffer, offset, minOf(length, remaining + 1))
            if (count > 0) {
                remaining -= count
                require(remaining >= 0) { TOO_LARGE }
            }
            return count
        }
        override fun available(): Int = minOf(super.available(), remaining, 8192)
    }

    fun number(text: String): Float =
        text.toFloatOrNull()?.takeIf { it.isFinite() } ?: error("قيمة رقمية غير صالحة في الملف")

    fun xml(stream: InputStream): org.w3c.dom.Document {
        val bytes = bounded(stream, 4 * 1024 * 1024).readBytes()
        val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes))
            .toString().removePrefix("\uFEFF")
        require('\u0000' !in text && !text.contains("<!DOCTYPE", ignoreCase = true)) {
            "صيغة XML غير مدعومة"
        }
        // Preflight the same decoded text before constructing a DOM on Android.
        val parser = android.util.Xml.newPullParser()
        parser.setInput(StringReader(text))
        var elements = 0
        while (parser.nextToken() != XmlPullParser.END_DOCUMENT) {
            require(parser.eventType != XmlPullParser.DOCDECL)
            if (parser.eventType == XmlPullParser.START_TAG) {
                require(++elements <= 80_000 && parser.depth <= 64) { TOO_LARGE }
            }
        }
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        builder.setEntityResolver { _, _ -> error("مراجع XML الخارجية غير مدعومة") }
        return builder.parse(InputSource(StringReader(text)))
    }
}
