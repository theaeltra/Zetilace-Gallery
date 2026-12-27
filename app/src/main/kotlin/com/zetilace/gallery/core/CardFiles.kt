package com.zetilace.gallery.core

/**
 * Changes files on memory cards, where Android 8 to 10 does not let apps write by path. The native library calls the
 * functions by name, with paths in UTF-8. They return a negative errno if they fail, and never replace a file.
 */
internal interface CardFiles {
    /** Only paths below these are passed to the functions. */
    val roots: List<String>

    /** Returns a file descriptor that the caller has to close. */
    fun create(path: ByteArray): Int

    /** Fails with EXDEV if both the folder and the name are different. */
    fun rename(from: ByteArray, to: ByteArray): Int

    fun remove(path: ByteArray): Int

    fun createFolder(path: ByteArray): Int
}
