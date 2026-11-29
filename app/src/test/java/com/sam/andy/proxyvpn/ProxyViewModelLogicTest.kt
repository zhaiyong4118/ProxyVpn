package com.sam.andy.proxyvpn

import com.sam.andy.proxyvpn.data.ProxyConfigRepository
import com.sam.andy.proxyvpn.model.ConnectivityCheckResult
import com.sam.andy.proxyvpn.model.ProxyProfile
import com.sam.andy.proxyvpn.model.ProxyProtocol
import com.sam.andy.proxyvpn.model.VpnConnectionState
import com.sam.andy.proxyvpn.model.VpnRuntimeStatus
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import com.sam.andy.proxyvpn.ui.ProxyActionController
import com.sam.andy.proxyvpn.ui.ProxyEvent
import com.sam.andy.proxyvpn.ui.ProxyVpnBridge
import com.sam.andy.proxyvpn.ui.compactUnreachableLabel
import com.sam.andy.proxyvpn.ui.createConsumeUpwardSheetOverscrollConnection
import com.sam.andy.proxyvpn.ui.moveItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyViewModelLogicTest {

    private class InMemoryStore : ProxyConfigRepository.KeyValueStore {
        private val map = HashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
    }

    private class FakeVpnBridge : ProxyVpnBridge {
        val startedProfiles = mutableListOf<ProxyProfile>()
        val switchedProfileIds = mutableListOf<String>()
        var stopCount = 0
        var tileRefreshCount = 0

        override fun start(profile: ProxyProfile) {
            startedProfiles += profile
        }

        override fun stop() {
            stopCount++
        }

        override fun switchProfile(profileId: String) {
            switchedProfileIds += profileId
        }

        override fun requestTileRefresh() {
            tileRefreshCount++
        }
    }

    private data class Harness(
        val repository: ProxyConfigRepository,
        val vpnStatus: MutableStateFlow<VpnRuntimeStatus>,
        val vpnBridge: FakeVpnBridge,
        val scope: CoroutineScope,
        val controller: ProxyActionController,
    )

    private fun createHarness(
        vpnState: VpnConnectionState = VpnConnectionState.DISCONNECTED,
        connectivityProbe: suspend (String, Int, ProxyProtocol) -> ConnectivityCheckResult = { _, _, _ ->
            ConnectivityCheckResult.Reachable(10L, "HTTP 代理可用")
        },
    ): Harness {
        val repository = ProxyConfigRepository.createForTest(InMemoryStore())
        val activeProfile = if (vpnState == VpnConnectionState.CONNECTED || vpnState == VpnConnectionState.CONNECTING) {
            repository.currentState.selectedProfile
        } else {
            null
        }
        val vpnStatus = MutableStateFlow(
            VpnRuntimeStatus(
                state = vpnState,
                activeProfile = activeProfile,
            )
        )
        val bridge = FakeVpnBridge()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = ProxyActionController(
            repository = repository,
            vpnStatusFlow = vpnStatus,
            vpnBridge = bridge,
            scope = scope,
            connectivityProbe = connectivityProbe,
            isTunBackendAvailable = true,
            sharingStarted = SharingStarted.Eagerly,
        )
        return Harness(repository, vpnStatus, bridge, scope, controller)
    }

    @Test
    fun saveNewProfile_whileVpnConnected_doesNotSelectNewProfileOrSwitchVpn() {
        val h = createHarness(vpnState = VpnConnectionState.CONNECTED)
        try {
            val runningProfile = h.repository.currentState.selectedProfile!!
            val newProfile = ProxyProfile(
                id = "new-while-running",
                name = "New Proxy",
                host = "192.168.10.99",
                port = 8888,
                protocol = ProxyProtocol.HTTP,
            )

            h.controller.onEvent(ProxyEvent.OpenAddProfileEditor)
            h.controller.onEvent(ProxyEvent.SaveProfile(newProfile))

            val state = h.controller.uiState.value
            assertTrue(state.config.profiles.any { it.id == newProfile.id })
            // Must keep running profile selected, NOT the newly added one.
            assertEquals(runningProfile.id, state.config.selectedProfileId)
            assertEquals(runningProfile.id, state.config.selectedProfile?.id)
            assertEquals(runningProfile.id, state.vpnStatus.activeProfile?.id)
            assertTrue(h.vpnBridge.switchedProfileIds.isEmpty())
            assertEquals(0, h.vpnBridge.stopCount)
            assertFalse(state.isProfileEditorVisible)
        } finally {
            h.scope.cancel()
        }
    }

    @Test
    fun saveNewProfile_whileVpnConnecting_doesNotSelectNewProfileOrSwitchVpn() {
        val h = createHarness(vpnState = VpnConnectionState.CONNECTING)
        try {
            val connectingProfile = h.repository.currentState.selectedProfile!!
            val newProfile = ProxyProfile(
                id = "new-while-connecting",
                name = "Another Proxy",
                host = "10.0.0.8",
                port = 1080,
                protocol = ProxyProtocol.SOCKS5,
            )

            h.controller.onEvent(ProxyEvent.SaveProfile(newProfile))

            val state = h.controller.uiState.value
            assertTrue(state.config.profiles.any { it.id == newProfile.id })
            assertEquals(connectingProfile.id, state.config.selectedProfileId)
            assertTrue(h.vpnBridge.switchedProfileIds.isEmpty())
            assertEquals(0, h.vpnBridge.stopCount)
        } finally {
            h.scope.cancel()
        }
    }

    @Test
    fun saveNewProfile_whileVpnDisconnected_keepsPreviousSelection() {
        val h = createHarness(vpnState = VpnConnectionState.DISCONNECTED)
        try {
            val initialSelectedId = h.repository.currentState.selectedProfileId
            val newProfile = ProxyProfile(
                id = "new-while-disconnected",
                name = "Extra Proxy",
                host = "192.168.1.50",
                port = 9090,
            )

            h.controller.onEvent(ProxyEvent.SaveProfile(newProfile))

            val state = h.controller.uiState.value
            assertTrue(state.config.profiles.any { it.id == newProfile.id })
            assertEquals(initialSelectedId, state.config.selectedProfileId)
            assertTrue(h.vpnBridge.switchedProfileIds.isEmpty())
        } finally {
            h.scope.cancel()
        }
    }

    @Test
    fun saveNewProfile_whenProfileListEmpty_selectsFirstAddedProfile() {
        val h = createHarness(vpnState = VpnConnectionState.DISCONNECTED)
        try {
            h.repository.currentState.profiles.map { it.id }.forEach {
                h.repository.deleteProfile(it)
            }
            assertTrue(h.controller.uiState.value.config.profiles.isEmpty())

            val firstProfile = ProxyProfile(
                id = "brand-new-first",
                name = "First Proxy",
                host = "127.0.0.1",
                port = 9090,
            )
            h.controller.onEvent(ProxyEvent.SaveProfile(firstProfile))

            val state = h.controller.uiState.value
            assertEquals(listOf(firstProfile.id), state.config.profiles.map { it.id })
            assertEquals(firstProfile.id, state.config.selectedProfileId)
        } finally {
            h.scope.cancel()
        }
    }

    @Test
    fun editNonRunningProfile_whileVpnConnected_doesNotChangeSelectionOrRestartVpn() {
        val h = createHarness(vpnState = VpnConnectionState.CONNECTED)
        try {
            val runningProfile = h.repository.currentState.selectedProfile!!
            val otherProfile = h.repository.currentState.profiles.first { it.id != runningProfile.id }

            h.controller.onEvent(
                ProxyEvent.SaveProfile(otherProfile.copy(name = "Edited Other", port = 8899))
            )

            val state = h.controller.uiState.value
            assertEquals(runningProfile.id, state.config.selectedProfileId)
            assertEquals("Edited Other", state.config.profiles.first { it.id == otherProfile.id }.name)
            assertTrue(h.vpnBridge.switchedProfileIds.isEmpty())
            assertEquals(0, h.vpnBridge.stopCount)
        } finally {
            h.scope.cancel()
        }
    }

    @Test
    fun editRunningProfile_whileVpnConnected_keepsSelectionAndTriggersSwitchProfile() {
        val h = createHarness(vpnState = VpnConnectionState.CONNECTED)
        try {
            val runningProfile = h.repository.currentState.selectedProfile!!

            h.controller.onEvent(
                ProxyEvent.SaveProfile(runningProfile.copy(port = 9999))
            )

            val state = h.controller.uiState.value
            assertEquals(runningProfile.id, state.config.selectedProfileId)
            assertEquals(9999, state.config.selectedProfile?.port)
            assertEquals(listOf(runningProfile.id), h.vpnBridge.switchedProfileIds)
            assertEquals(0, h.vpnBridge.stopCount)
        } finally {
            h.scope.cancel()
        }
    }

    @Test
    fun selectNewlyAddedProfile_whileVpnConnected_updatesSelectionAndSwitchesVpn() {
        val h = createHarness(vpnState = VpnConnectionState.CONNECTED)
        try {
            val runningProfile = h.repository.currentState.selectedProfile!!
            val added = ProxyProfile(
                id = "added-then-selected",
                name = "Switch Target",
                host = "192.168.5.5",
                port = 8888,
            )

            // Step 1: Adding does not select or switch.
            h.controller.onEvent(ProxyEvent.SaveProfile(added))
            assertEquals(runningProfile.id, h.controller.uiState.value.config.selectedProfileId)
            assertTrue(h.vpnBridge.switchedProfileIds.isEmpty())

            // Step 2: Explicitly tapping the new card switches both selection and active VPN.
            h.controller.onEvent(ProxyEvent.SelectProfile(added.id))
            assertEquals(added.id, h.controller.uiState.value.config.selectedProfileId)
            assertEquals(listOf(added.id), h.vpnBridge.switchedProfileIds)
        } finally {
            h.scope.cancel()
        }
    }

    @Test
    fun deleteProfiles_whileVpnConnected_onlyStopsVpnWhenDeletingActiveProfile() {
        val h = createHarness(vpnState = VpnConnectionState.CONNECTED)
        try {
            val runningProfile = h.repository.currentState.selectedProfile!!
            val otherProfile = h.repository.currentState.profiles.first { it.id != runningProfile.id }

            // Deleting non-running profile keeps VPN active and selection intact.
            h.controller.onEvent(ProxyEvent.RequestDeleteProfile(otherProfile))
            h.controller.onEvent(ProxyEvent.ConfirmDeleteProfile)
            assertEquals(runningProfile.id, h.controller.uiState.value.config.selectedProfileId)
            assertEquals(0, h.vpnBridge.stopCount)

            // Deleting running profile stops VPN.
            h.controller.onEvent(ProxyEvent.RequestDeleteProfile(runningProfile))
            h.controller.onEvent(ProxyEvent.ConfirmDeleteProfile)
            assertEquals(1, h.vpnBridge.stopCount)
        } finally {
            h.scope.cancel()
        }
    }

    @Test
    fun testAllProfiles_checksAllProfilesConcurrentlyAndClearsTestingFlag() = runBlocking {
        val gateFast = CompletableDeferred<ConnectivityCheckResult>()
        val gateSlow = CompletableDeferred<ConnectivityCheckResult>()
        val h = createHarness(
            connectivityProbe = { host, _, _ ->
                if (host == "127.0.0.1") gateFast.await() else gateSlow.await()
            }
        )
        try {
            val profiles = h.repository.currentState.profiles
            assertEquals(2, profiles.size)
            val fastProfile = profiles.first { it.host == "127.0.0.1" }
            val slowProfile = profiles.first { it.host != "127.0.0.1" }

            h.controller.onEvent(ProxyEvent.TestAllProfiles)

            // Both immediately enter Checking state and isTestingAll is true.
            val midState = h.controller.uiState.value
            assertTrue(midState.isTestingAll)
            assertEquals(ConnectivityCheckResult.Checking, midState.connectivityResults[fastProfile.id])
            assertEquals(ConnectivityCheckResult.Checking, midState.connectivityResults[slowProfile.id])

            // Fast profile completes first and updates immediately while slow is still checking.
            val fastResult = ConnectivityCheckResult.Reachable(6L, "HTTP 代理可用")
            gateFast.complete(fastResult)
            val partialState = h.controller.uiState.value
            assertTrue(partialState.isTestingAll)
            assertEquals(fastResult, partialState.connectivityResults[fastProfile.id])
            assertEquals(ConnectivityCheckResult.Checking, partialState.connectivityResults[slowProfile.id])

            // Slow profile completes and isTestingAll becomes false.
            val slowResult = ConnectivityCheckResult.Unreachable("连接超时（目标未启动服务）")
            gateSlow.complete(slowResult)
            val doneState = h.controller.uiState.value
            assertFalse(doneState.isTestingAll)
            assertEquals(fastResult, doneState.connectivityResults[fastProfile.id])
            assertEquals(slowResult, doneState.connectivityResults[slowProfile.id])
        } finally {
            h.scope.cancel()
        }
    }

    @Test
    fun testAllProfiles_emptyListIsNoOp() {
        val h = createHarness()
        try {
            h.repository.currentState.profiles.map { it.id }.forEach {
                h.repository.deleteProfile(it)
            }
            h.controller.onEvent(ProxyEvent.TestAllProfiles)

            val state = h.controller.uiState.value
            assertFalse(state.isTestingAll)
            assertTrue(state.connectivityResults.isEmpty())
        } finally {
            h.scope.cancel()
        }
    }

    @Test
    fun reorderProfiles_whileVpnConnected_persistsOrderWithoutRestartingVpn() {
        val h = createHarness(vpnState = VpnConnectionState.CONNECTED)
        try {
            val runningProfile = h.repository.currentState.selectedProfile!!
            val beforeIds = h.controller.uiState.value.config.profiles.map { it.id }
            val reversed = beforeIds.reversed()

            h.controller.onEvent(ProxyEvent.ReorderProfiles(reversed))

            val state = h.controller.uiState.value
            assertEquals(reversed, state.config.profiles.map { it.id })
            assertEquals(runningProfile.id, state.config.selectedProfileId)
            assertTrue(h.vpnBridge.switchedProfileIds.isEmpty())
            assertEquals(0, h.vpnBridge.stopCount)
        } finally {
            h.scope.cancel()
        }
    }

    @Test
    fun compactUnreachableLabel_mapsKnownErrorReasonsToShortLabels() {
        assertEquals("超时", compactUnreachableLabel("连接超时（目标未启动服务、不在同一网段或被防火墙拦截）"))
        assertEquals("被拒绝", compactUnreachableLabel("连接被拒绝（目标端口未启动服务）"))
        assertEquals("无法解析", compactUnreachableLabel("无法解析主机名"))
        assertEquals("连接中断", compactUnreachableLabel("连接已断开（目标端口未启动服务）"))
        assertEquals("连接中断", compactUnreachableLabel("连接中断（目标端口未启动服务: reset）"))
        assertEquals("无响应", compactUnreachableLabel("无响应（目标端口未启动服务）"))
        assertEquals("协议异常", compactUnreachableLabel("目标端口响应非 HTTP 协议"))
        assertEquals("协议异常", compactUnreachableLabel("目标端口不是 SOCKS5 服务"))
        assertEquals("需鉴权", compactUnreachableLabel("SOCKS5 服务需要鉴权"))
        assertEquals("地址无效", compactUnreachableLabel("地址或端口无效"))
        assertEquals("不可达", compactUnreachableLabel("未知网络错误"))
    }

    @Test
    fun moveItem_movesValidIndicesAndIgnoresInvalidBounds() {
        val items = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), items.moveItem(0, 2))
        assertEquals(listOf("a", "d", "b", "c"), items.moveItem(3, 1))
        assertEquals(items, items.moveItem(1, 1))
        assertEquals(items, items.moveItem(-1, 2))
        assertEquals(items, items.moveItem(0, 99))
    }

    @Test
    fun consumeUpwardSheetOverscroll_swallowsUpwardOnlyAndAllowsDownwardDismiss() = runBlocking {
        val conn = createConsumeUpwardSheetOverscrollConnection()

        // Upward leftover scroll/fling (available.y < 0) must be consumed.
        assertEquals(
            Offset(0f, -120f),
            conn.onPostScroll(Offset.Zero, Offset(15f, -120f), NestedScrollSource.UserInput),
        )
        assertEquals(
            Velocity(0f, -5000f),
            conn.onPostFling(Velocity.Zero, Velocity(200f, -5000f)),
        )

        // Downward leftover scroll/fling (available.y > 0) must pass through for pull-to-dismiss.
        assertEquals(
            Offset.Zero,
            conn.onPostScroll(Offset.Zero, Offset(0f, 120f), NestedScrollSource.UserInput),
        )
        assertEquals(
            Velocity.Zero,
            conn.onPostFling(Velocity.Zero, Velocity(0f, 3000f)),
        )

        // Pre-scroll / pre-fling should never be intercepted so sheet expansion gestures still work.
        assertEquals(
            Offset.Zero,
            conn.onPreScroll(Offset(0f, -100f), NestedScrollSource.UserInput),
        )
        assertEquals(
            Velocity.Zero,
            conn.onPreFling(Velocity(0f, -3000f)),
        )
    }
}
