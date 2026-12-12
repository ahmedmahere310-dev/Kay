package com.example.system

import android.content.Context
import android.os.Process
import androidx.annotation.Keep
import kotlin.system.exitProcess

/**
 * Privileged UserService spawned by Shizuku under UID 2000 (ADB Shell) or UID 0 (Root).
 * Runs inside an isolated app_process hosted by Shizuku with INJECT_EVENTS privileges.
 */
@Keep
class ShizukuInputUserService : ISystemInputService.Stub {

    private val core = InputInjectorCore()

    @Keep
    constructor() : super() {
        core.init()
    }

    @Keep
    @Suppress("UNUSED_PARAMETER")
    constructor(context: Context) : super() {
        core.init()
    }

    override fun getUid(): Int {
        return Process.myUid()
    }

    override fun setScreenSize(width: Float, height: Float) {
        core.setScreenSize(width, height)
    }

    override fun injectMouseMoveTo(x: Float, y: Float) {
        core.moveTo(x, y)
    }

    override fun injectMouseMoveBy(dx: Float, dy: Float) {
        core.moveBy(dx, dy)
    }

    override fun injectMouseButton(button: String?, action: String?, x: Float, y: Float) {
        core.mouseButton(button ?: "left", action ?: "click", x, y)
    }

    override fun injectMouseScroll(dx: Float, dy: Float, x: Float, y: Float) {
        core.mouseScroll(dx, dy, x, y)
    }

    override fun injectKey(action: Int, keyCode: Int, metaState: Int) {
        core.sendKey(action, keyCode, metaState)
    }

    override fun injectAsciiText(text: String?) {
        if (!text.isNullOrEmpty()) {
            core.sendAsciiText(text)
        }
    }

    override fun releaseAll() {
        core.releaseAll()
    }

    override fun destroy() {
        try {
            core.releaseAll()
        } catch (_: Throwable) {}
        exitProcess(0)
    }
}
