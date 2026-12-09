package org.duofold.live

import android.os.Bundle
import android.os.Parcel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SceneReplyParcelTest {
    private fun received(reply: B8SceneReply): Bundle {
        val parcel = Parcel.obtain()
        try {
            val out = Bundle()
            reply.writeTo(out)
            parcel.writeBundle(out)
            parcel.setDataPosition(0)
            return parcel.readBundle(javaClass.classLoader)!!
        } finally {
            parcel.recycle()
        }
    }

    @Test fun readyReplyPreservesFreshnessPhysicalIdentityAndPresentation() {
        val b = received(B8SceneReply.Ready(101, 2, 300, 207, 245, "inner", 4, 283, 265, "inner",
            "cover", 1, false, true, "inner", 291, true, false))
        assertEquals(18, b.size())
        val times = mapOf("session" to 101L, "observedAt" to 300L, "pauseReturnAt" to 207L,
            "pauseCompleteAt" to 245L, "primaryCheck" to 4L, "readyAt" to 283L,
            "readyStartedAt" to 265L, "commitAt" to 291L)
        times.forEach { (key, time) -> assertEquals(time, b.getLong(key)) }
        assertEquals(2, b.getInt("sceneRevision"))
        assertEquals(1, b.getInt("capturedRevision"))
        assertEquals("inner", b.getString("pauseCompletePhysical"))
        assertEquals("inner", b.getString("readyPhysical"))
        assertEquals("inner", b.getString("primary"))
        assertEquals("cover", b.getString("capturedPhysical"))
        assertFalse(b.getBoolean("capturePaused", true))
        assertTrue(b.getBoolean("prepared"))
        assertTrue(b.getBoolean("animated"))
        assertFalse(b.getBoolean("nativePrimary", true))
    }

    @Test fun heldAndEmptyCannotReplayEarlierReadiness() {
        val held = received(B8SceneReply.Held(8, 125))
        assertEquals(setOf("session", "heldUntil"), held.keySet())
        assertEquals(8L, held.getLong("session"))
        assertEquals(125L, held.getLong("heldUntil"))
        assertTrue(received(B8SceneReply.Empty).isEmpty)
    }
}
