package com.sam.andy.proxyvpn

import com.sam.andy.proxyvpn.data.ProxyConfigCodec
import com.sam.andy.proxyvpn.data.ProxyConfigRepository
import com.sam.andy.proxyvpn.model.AppFilterConfig
import com.sam.andy.proxyvpn.model.AppFilterMode
import com.sam.andy.proxyvpn.model.ProxyConfigState
import com.sam.andy.proxyvpn.model.ProxyEngineMode
import com.sam.andy.proxyvpn.model.ProxyProfile
import com.sam.andy.proxyvpn.model.ProxyProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyConfigRepositoryTest {

    private class InMemoryStore : ProxyConfigRepository.KeyValueStore {
        private val map = HashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
    }

    @Test
    fun codec_roundTripsProfilesAndFiltersWithSpecialChars() {
        val original = ProxyConfigState(
            profiles = listOf(
                ProxyProfile(
                    id = "p-1",
                    name = "Mac \"Studio\" · 公司",
                    host = "192.168.10.22",
                    port = 9090,
                    protocol = ProxyProtocol.HTTP,
                    bypassHosts = listOf("localhost", "127.0.0.1", "*.internal"),
                    note = "Line1\nLine2 \\ test",
                    updatedAt = 123456789L,
                ),
                ProxyProfile(
                    id = "p-2",
                    name = "Home SOCKS5",
                    host = "10.0.0.5",
                    port = 1080,
                    protocol = ProxyProtocol.SOCKS5,
                    bypassHosts = emptyList(),
                    note = "",
                    updatedAt = 987654321L,
                ),
            ),
            selectedProfileId = "p-2",
            engineMode = ProxyEngineMode.TUN_FORWARD,
            appFilter = AppFilterConfig(
                mode = AppFilterMode.ALLOW_LIST,
                selectedPackages = setOf("com.example.app", "com.android.chrome"),
            ),
        )

        val encoded = ProxyConfigCodec.encode(original)
        val decoded = ProxyConfigCodec.decode(encoded)

        assertNotNull(decoded)
        assertEquals(original, decoded)
    }

    @Test
    fun repository_crudAndSelectionFallbackWorks() {
        val store = InMemoryStore()
        val repo = ProxyConfigRepository.createForTest(store)

        // Starter templates should exist on first init.
        assertTrue(repo.currentState.profiles.isNotEmpty())

        val added = repo.upsertProfile(
            ProxyProfile(
                id = "custom-1",
                name = "Test Mac",
                host = "192.168.2.50",
                port = 8989,
                protocol = ProxyProtocol.SOCKS5,
            )
        )
        assertEquals("custom-1", repo.currentState.selectedProfileId)
        assertEquals(added.id, repo.currentState.selectedProfile?.id)

        repo.setAppFilterMode(AppFilterMode.ALLOW_LIST)
        repo.togglePackageSelection("com.example.target")
        assertTrue("com.example.target" in repo.currentState.appFilter.selectedPackages)

        // Recreate repository from same backing store to verify persistence.
        val reloaded = ProxyConfigRepository.createForTest(store)
        assertEquals("custom-1", reloaded.currentState.selectedProfileId)
        assertEquals(AppFilterMode.ALLOW_LIST, reloaded.currentState.appFilter.mode)
        assertEquals(setOf("com.example.target"), reloaded.currentState.appFilter.selectedPackages)

        // Deleting active profile falls back to first remaining profile.
        reloaded.deleteProfile("custom-1")
        assertTrue(reloaded.currentState.profiles.none { it.id == "custom-1" })
        assertNotNull(reloaded.currentState.selectedProfileId)
    }
}
