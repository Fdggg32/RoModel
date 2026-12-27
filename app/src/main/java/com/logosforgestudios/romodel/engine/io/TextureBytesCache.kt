package com.logosforgestudios.romodel.engine.io

/** Encoded textures kept between GLB exports, so a mesh edit does not decode them again. */
internal object TextureBytesCache {
    private const val MAX_BYTES = 32 * 1024 * 1024

    private val entries = LinkedHashMap<String, ByteArray>(16, 0.75f, true)
    private var bytes = 0

    @Synchronized
    fun getOrPut(key: String, create: () -> ByteArray?): ByteArray? {
        entries[key]?.let { return it }
        val value = create() ?: return null
        if (value.size <= MAX_BYTES) {
            entries[key] = value
            bytes += value.size
            val oldest = entries.values.iterator()
            while (bytes > MAX_BYTES && oldest.hasNext()) {
                bytes -= oldest.next().size
                oldest.remove()
            }
        }
        return value
    }

    @Synchronized
    fun clear() {
        entries.clear()
        bytes = 0
    }
}
