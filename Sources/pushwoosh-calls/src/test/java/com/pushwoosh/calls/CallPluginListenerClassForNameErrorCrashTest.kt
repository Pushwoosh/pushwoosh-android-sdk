package com.pushwoosh.calls

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import com.pushwoosh.calls.listener.PushwooshCallEventListener
import com.pushwoosh.internal.platform.AndroidPlatformModule
import com.pushwoosh.internal.platform.prefs.PrefsProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner

/**
 * Guards crash-callplugin-listener-classforname-error: a host that names a custom CallEventListener
 * via the AndroidManifest.xml meta-data key `com.pushwoosh.CALL_EVENT_LISTENER`, where the class
 * exists but fails to load (throwing <clinit>), makes
 * PushwooshCallPlugin.resolveCallEventListener() call the one-arg Class.forName (initialize=true),
 * which throws an ExceptionInInitializerError. That is an Error, not an Exception; the
 * catch(LinkageError) next to catch(Exception) turns it into the same fallback as a missing class,
 * so the plugin constructor (run eagerly at SDK init) survives.
 */
@RunWith(RobolectricTestRunner::class)
class CallPluginListenerClassForNameErrorCrashTest {

    companion object {
        private const val META_KEY = "com.pushwoosh.CALL_EVENT_LISTENER"
        private const val TEST_PACKAGE = "com.pushwoosh.calls.test"
        private const val THROWING_CLINIT_CLASS =
            "com.pushwoosh.calls.test.ThrowingClinitCallEventListener"
    }

    // Builds a context whose application meta-data carries the CALL_EVENT_LISTENER key pointing at
    // `listenerClassName`, mirroring what resolveCallEventListener() reads from the host manifest.
    private fun contextWithListenerMeta(listenerClassName: String?): Context {
        val context = Mockito.mock(Context::class.java)
        val packageManager = Mockito.mock(PackageManager::class.java)
        val applicationInfo = ApplicationInfo()
        applicationInfo.metaData =
            Bundle().apply { listenerClassName?.let { putString(META_KEY, it) } }
        Mockito.`when`(context.packageName).thenReturn(TEST_PACKAGE)
        Mockito.`when`(context.packageManager).thenReturn(packageManager)
        Mockito.`when`(
                packageManager.getApplicationInfo(TEST_PACKAGE, PackageManager.GET_META_DATA))
            .thenReturn(applicationInfo)
        return context
    }

    // The sole trigger of the throwing-clinit fixture: an ExceptionInInitializerError fires only on
    // the first init attempt per classloader, so keep exactly one initializing test in this file.
    @Test
    fun construct_throwingClinitListener_linkageErrorFallsBackToDefault() {
        val context = contextWithListenerMeta(THROWING_CLINIT_CLASS)
        val prefsProvider = Mockito.mock(PrefsProvider::class.java)
        Mockito.mockStatic(AndroidPlatformModule::class.java).use { mocked ->
            mocked
                .`when`<Context?> { AndroidPlatformModule.getApplicationContext() }
                .thenReturn(context)
            mocked
                .`when`<PrefsProvider?> { AndroidPlatformModule.getPrefsProvider() }
                .thenReturn(prefsProvider)

            val plugin = PushwooshCallPlugin()

            assertTrue(
                "a listener class failing in <clinit> must fall back to the default PushwooshCallEventListener",
                plugin.callEventListener is PushwooshCallEventListener)
        }
    }

    // Control: a class name that does not resolve takes the ClassNotFoundException path to the same
    // default listener the LinkageError path above must reach.
    @Test
    fun construct_unknownListenerClass_swallowedFallsBackToDefault() {
        val context = contextWithListenerMeta("com.does.not.Exist")
        val prefsProvider = Mockito.mock(PrefsProvider::class.java)
        Mockito.mockStatic(AndroidPlatformModule::class.java).use { mocked ->
            mocked
                .`when`<Context?> { AndroidPlatformModule.getApplicationContext() }
                .thenReturn(context)
            mocked
                .`when`<PrefsProvider?> { AndroidPlatformModule.getPrefsProvider() }
                .thenReturn(prefsProvider)

            val plugin = PushwooshCallPlugin()

            assertTrue(
                "unresolved listener class must fall back to the default PushwooshCallEventListener",
                plugin.callEventListener is PushwooshCallEventListener)
        }
    }
}
