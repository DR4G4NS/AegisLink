package dev.aegis.remote.android.ui.remote

import kotlin.test.Test
import kotlin.test.assertEquals

class ViewerFeedbackTest {
    @Test
    fun deliveryRequiresASendRatherThanAPreview() {
        assertEquals(RemoteActionNotice.Sent, remoteActionNotice("Sent ClipboardSync through native WebRTC DataChannel for session abc."))
        assertEquals(RemoteActionNotice.Sent, remoteActionNotice("Sent Enter through relay protocol channel for session abc."))
        assertEquals(RemoteActionNotice.StartSession, remoteActionNotice("Prepared Enter preview payload. Start a local or relay WebRTC session."))
        assertEquals(RemoteActionNotice.Unavailable, remoteActionNotice("Prepared Enter payload for session abc, but send failed: timeout"))
    }

    @Test
    fun securityDecisionsStayDistinctWithoutShowingPrivateReasons() {
        assertEquals(RemoteActionNotice.Blocked, remoteActionNotice("Automatic clipboard sync blocked: secret"))
        assertEquals(RemoteActionNotice.Confirmation, remoteActionNotice("Clipboard sync requires confirmation: secret"))
        assertEquals(RemoteActionNotice.Permission, remoteActionNotice("Remote input is not permitted for this profile."))
        assertEquals(RemoteActionNotice.Unavailable, remoteActionNotice("Unexpected SDP contents for session xyz"))
    }
}
