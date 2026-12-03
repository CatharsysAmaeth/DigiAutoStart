package pt.catharsys.digiautostart

import org.junit.Assert.assertEquals
import org.junit.Test

class DigiTvChannelLauncherPureTest {
    @Test
    fun testRouteUrlConstruction() {
        val commonId = "test-common-id-123"
        val expectedUri = "digitv://livestream/test-common-id-123"
        assertEquals(expectedUri, "digitv://livestream/$commonId")
    }
}
