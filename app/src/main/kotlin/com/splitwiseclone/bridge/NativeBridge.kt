package com.splitwiseclone.bridge

/**
 * Low-level JNI binding into the Rust `splitwise_core` shared library.
 *
 * Exported native symbols expected in `libsplitwise_core.so`:
 * - `Java_com_splitwiseclone_bridge_NativeBridge_executeCommand`
 * - `Java_com_splitwiseclone_bridge_NativeBridge_getEngineVersion`
 */
object NativeBridge {
    private val loadError: Throwable? = try {
        System.loadLibrary("splitwise_core")
        null
    } catch (t: UnsatisfiedLinkError) {
        t
    }

    val isLoaded: Boolean
        get() = loadError == null

    fun loadFailure(): Throwable? = loadError

    @JvmStatic
    external fun executeCommand(dataDir: String, requestJson: String): String

    @JvmStatic
    external fun getEngineVersion(): String
}
