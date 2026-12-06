package kr.javajoa.geckoviewtv

import android.util.Log
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

internal class ContentBlocker(
    runtime: GeckoRuntime,
    private val data: BrowserData,
    private val onChange: () -> Unit,
) {
    private val controller = runtime.webExtensionController
    private var extension: WebExtension? = null
    private var applied = false
    private var busy = false
    private var failed = false

    val label: String
        get() = when {
            busy -> "uBO Lite 준비 중"
            failed -> "uBO Lite 재시도"
            applied -> "uBO Lite 켜짐"
            else -> "uBO Lite 꺼짐"
        }

    fun prepare() {
        if (busy) return
        busy = true
        failed = false
        onChange()
        controller.ensureBuiltIn("resource://android/assets/ubol/", "uBOLiteRedux@raymondhill.net")
            .accept({ installed -> if (installed != null) apply(installed, data.blockingEnabled) else fail(null) }, ::fail)
    }

    fun toggle() {
        if (busy) return
        val installed = extension
        if (failed || installed == null) {
            prepare()
            return
        }
        busy = true
        onChange()
        apply(installed, !applied)
    }

    private fun apply(installed: WebExtension, enabled: Boolean) {
        val source = WebExtensionController.EnableSource.USER
        val changed = if (enabled) controller.enable(installed, source) else controller.disable(installed, source)
        changed.accept({ updated ->
            if (updated == null) {
                fail(null)
            } else {
                extension = updated
                applied = enabled
                data.blockingEnabled = enabled
                busy = false
                onChange()
            }
        }, ::fail)
    }

    private fun fail(error: Throwable?) {
        if (error != null) Log.w("ContentBlocker", "Unable to initialize uBlock Origin Lite", error)
        busy = false
        failed = true
        onChange()
    }
}
