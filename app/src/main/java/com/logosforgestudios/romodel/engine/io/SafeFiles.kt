package com.logosforgestudios.romodel.engine.io

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** File replacement that never leaves the only copy of a project half written. */
object SafeFiles {

    fun backupOf(target: File): File = File(target.path + ".bak")

    /**
     * Writes [content] to a temporary file, syncs it, then moves it over [target] in one step.
     * The previous version is kept as `.bak` only when [isValid] accepts it, so a damaged file
     * never replaces a good backup. On failure [target] is left as it was.
     */
    @Synchronized
    fun write(target: File, content: ByteArray, isValid: (File) -> Boolean = { true }) {
        val parent = target.absoluteFile.parentFile ?: throw IOException("no parent directory")
        if (!parent.isDirectory && !parent.mkdirs()) throw IOException("cannot create $parent")
        val temp = File.createTempFile("save-", ".tmp", parent)
        try {
            FileOutputStream(temp).use { out ->
                out.write(content)
                out.fd.sync()
            }
            if (target.isFile && isValid(target)) {
                val copy = File.createTempFile("bak-", ".tmp", parent)
                try {
                    target.copyTo(copy, overwrite = true)
                    move(copy, backupOf(target))
                } finally {
                    copy.delete()
                }
            }
            move(temp, target)
        } finally {
            temp.delete()
        }
    }

    private fun move(from: File, to: File) {
        try {
            Files.move(
                from.toPath(), to.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
