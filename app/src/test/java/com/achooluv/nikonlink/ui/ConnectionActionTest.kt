package com.achooluv.nikonlink.ui

import com.achooluv.nikonlink.ConnState
import com.achooluv.nikonlink.data.ConnectMode
import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectionActionTest {
    @Test fun idleAndRetryRespectSelectedMode() {
        for (state in listOf(ConnState.Idle, ConnState.Error("timeout"))) {
            assertEquals(ConnectionAction.CONNECT, connectionAction(state, ConnectMode.AP))
            assertEquals(ConnectionAction.SCAN, connectionAction(state, ConnectMode.STA))
        }
    }

    @Test fun ringNeverStartsAnotherSessionWhileBusyOrConnected() {
        for (mode in ConnectMode.entries) {
            assertEquals(ConnectionAction.CANCEL, connectionAction(ConnState.Connecting("handshake"), mode))
            assertEquals(ConnectionAction.STOP_RECONNECT, connectionAction(ConnState.Reconnecting(2, 5), mode))
            assertEquals(ConnectionAction.DISCONNECT, connectionAction(ConnState.Connected("Z8"), mode))
        }
    }
}
