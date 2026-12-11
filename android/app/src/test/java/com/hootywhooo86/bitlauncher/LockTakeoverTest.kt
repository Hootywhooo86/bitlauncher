package com.hootywhooo86.bitlauncher

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.WindowManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * The pixel lock screen has to be there whenever the phone is locked, not only after the screen
 * goes off; and it has to let the screen go dark when it's left alone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LockTakeoverTest {
    private lateinit var service: LockService
    private val keyguard get() = service.getSystemService(android.app.KeyguardManager::class.java)

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun windows(): List<View> {
        val wm = service.getSystemService(WindowManager::class.java)
        return org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowWindowManagerImpl>(wm).views
    }

    private fun globalActions(): List<Int> = shadowOf(service).globalActionsPerformed

    private fun plug(on: Boolean) = service.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED)
        .putExtra(android.os.BatteryManager.EXTRA_PLUGGED, if (on) android.os.BatteryManager.BATTERY_PLUGGED_AC else 0)
        .putExtra(android.os.BatteryManager.EXTRA_LEVEL, 50)
        .putExtra(android.os.BatteryManager.EXTRA_SCALE, 100))

    @Before
    fun setUp() {
        service = Robolectric.setupService(LockService::class.java)
        Prefs(service).lockScreen = true
        plug(false)
        shadowOf(service.getSystemService(android.os.PowerManager::class.java)).setIsInteractive(true)
        service.connected()
        pass(2000)
    }

    @After
    fun tearDown() {
        shadowOf(keyguard).setKeyguardLocked(false)
        Prefs(service).lockScreen = false
        Prefs(service).lockAwakeCharging = false
    }

    @Test
    fun lockingWithoutTheScreenGoingOffStillBringsItUp() {
        assertTrue("unlocked: nothing", windows().isEmpty())
        // Folding the Fold shut locks it with the screen still on; the system's screens change.
        shadowOf(keyguard).setKeyguardLocked(true)
        val e = android.view.accessibility.AccessibilityEvent.obtain(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
        e.packageName = "com.android.systemui"
        service.onAccessibilityEvent(e)
        pass(1500)
        assertEquals(1, windows().size)
    }

    @Test
    fun theScreenComingOnCoversGooglesLockScreen() {
        shadowOf(keyguard).setKeyguardLocked(true)
        service.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
        pass(1500)
        assertEquals(1, windows().size)
    }

    @Test
    fun turningTheServiceOnWhileLockedCoversItAtOnce() {
        shadowOf(keyguard).setKeyguardLocked(true)
        service.connected()
        pass(1500)
        assertEquals(1, windows().size)
    }

    @Test
    fun putAwayForThePinPadItStaysAwayUntilUnlockedOrTheScreenGoesOff() {
        shadowOf(keyguard).setKeyguardLocked(true)
        assertTrue(service.showOverlay())
        pass(500)
        service.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
        pass(1500)
        assertEquals(1, windows().size)
        // The lock screen closes itself (as it does going to the PIN pad).
        closeOverlay()
        pass(500)
        assertTrue(windows().isEmpty())
        service.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
        pass(1500)
        assertTrue("not over the PIN pad", windows().isEmpty())
        // The screen goes off: back it comes.
        service.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        pass(500)
        assertEquals(1, windows().size)
    }

    @Test
    fun leftAloneTheScreenGoesOff() {
        shadowOf(keyguard).setKeyguardLocked(true)
        service.showOverlay()
        pass(9_000)
        assertFalse("not before ten seconds", AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN in globalActions())
        pass(2_000)
        assertTrue(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN in globalActions())
    }

    @Test
    fun touchingItKeepsItOn() {
        shadowOf(keyguard).setKeyguardLocked(true)
        Prefs(service).lockTimeout = 10
        service.showOverlay()
        pass(8_000)
        val w = windows()[0]
        val t = android.os.SystemClock.uptimeMillis()
        w.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 10f, 10f, 0))
        w.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 50, android.view.MotionEvent.ACTION_UP, 10f, 10f, 0))
        pass(8_000)
        assertFalse(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN in globalActions())
        pass(3_000)
        assertTrue(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN in globalActions())
    }

    @Test
    fun onTheChargerItGoesOffTooUnlessYouAskOtherwise() {
        shadowOf(keyguard).setKeyguardLocked(true)
        plug(true)
        service.showOverlay()
        pass(11_000)
        assertTrue("charging alone doesn't keep it on", AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN in globalActions())
        val lp = windows()[0].layoutParams as WindowManager.LayoutParams
        assertEquals(0, lp.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Test
    fun stayOnWhileChargingKeepsItLit() {
        shadowOf(keyguard).setKeyguardLocked(true)
        Prefs(service).lockAwakeCharging = true
        plug(true)
        service.showOverlay()
        pass(60_000)
        assertFalse(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN in globalActions())
        val lp = windows()[0].layoutParams as WindowManager.LayoutParams
        assertTrue(lp.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0)
        // Unplugged: the countdown starts.
        plug(false)
        service.sendBroadcast(Intent(Intent.ACTION_POWER_DISCONNECTED))
        pass(11_000)
        assertTrue(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN in globalActions())
        assertEquals(0, (windows()[0].layoutParams as WindowManager.LayoutParams).flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Test
    fun theTimeoutAndChargingChoiceAreBackedUp() {
        val prefs = Prefs(service)
        prefs.lockTimeout = 30
        prefs.lockAwakeCharging = true
        val json = prefs.toJson()
        prefs.lockTimeout = 10
        prefs.lockAwakeCharging = false
        prefs.restore(json)
        assertEquals(30, prefs.lockTimeout)
        assertTrue(prefs.lockAwakeCharging)
        prefs.lockTimeout = 10
    }

    /** What the lock screen does itself when it goes to the PIN pad or the camera. */
    private fun closeOverlay() {
        val f = LockService::class.java.getDeclaredField("overlay").apply { isAccessible = true }
        (f.get(service) as LockOverlay).close()
    }
}
