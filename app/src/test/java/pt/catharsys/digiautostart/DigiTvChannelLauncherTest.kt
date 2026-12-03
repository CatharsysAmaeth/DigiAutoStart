package pt.catharsys.digiautostart

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class DigiTvChannelLauncherTest {

    @Test
    fun testBuildChannelIntentWithCommonId() {
        val commonId = "test-channel-common-id-999"
        val intent = DigiTvChannelLauncher.buildChannelIntent(commonId)

        assertNotNull(intent)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("ro.digionline.tv", intent.package_)
        assertEquals("digitv://livestream/test-channel-common-id-999", intent.data.toString())
    }
}
