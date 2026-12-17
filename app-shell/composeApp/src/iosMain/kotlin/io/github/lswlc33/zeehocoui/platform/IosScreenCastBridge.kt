@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.lswlc33.zeehocoui.platform

import platform.UIKit.UIView

/** Host-side seam for the system ReplayKit picker and its Broadcast Upload extension. */
public interface IosScreenCastDelegate {
    public val pickerView: UIView
    public val targetAvailable: Boolean
    public fun start(): Boolean
    public fun stop(): Boolean
    public fun status(): Int
}
