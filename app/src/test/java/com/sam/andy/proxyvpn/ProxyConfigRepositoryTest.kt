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
import org.junit.Assert.assertNull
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
                    name = "Mac \"Studio\" \\ 公司",
                    host = "192.168.10.22",
                    port = 9090,
                    protocol = ProxyProtocol.HTTP,
                    bypassHosts = listOf("localhost", "127.0.0.1", "*.internal"),
                    updatedAt = 123456789L,
                ),
                ProxyProfile(
                    id = "p-2",
                    name = "Home SOCKS5",
                    host = "10.0.0.5",
                    port = 1080,
                    protocol = ProxyProtocol.SOCKS5,
                    bypassHosts = emptyList(),
                    updatedAt = 987654321L,
                ),
                ProxyProfile(
                    id = "p-3",
                    name = "Custom Raw TCP",
                    host = "192.168.10.30",
                    port = 9000,
                    protocol = ProxyProtocol.RAW_TCP,
                    bypassHosts = listOf("localhost", "127.0.0.1"),
                    forwardTargets = listOf("192.168.4.1:2018", "*:2018"),
                    updatedAt = 999999999L,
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
    fun codec_decodesLegacyJsonContainingNoteField() {
        val legacyJson = """
            {
              "selectedProfileId":"legacy-1",
              "engineMode":"SYSTEM_PROXY",
              "appFilterMode":"ALL_APPS",
              "selectedPackages":[],
              "profiles":[
                {
                  "id":"legacy-1",
                  "name":"Legacy Profile",
                  "host":"127.0.0.1",
                  "port":9090,
                  "protocol":"HTTP",
                  "bypassHosts":["localhost"],
                  "note":"old legacy note",
                  "updatedAt":1000
                }
              ]
            }
        """.trimIndent()

        val decoded = ProxyConfigCodec.decode(legacyJson)

        assertNotNull(decoded)
        assertEquals("legacy-1", decoded!!.selectedProfileId)
        assertEquals(1, decoded.profiles.size)
        assertEquals("Legacy Profile", decoded.profiles.first().name)
        assertEquals("127.0.0.1:9090", decoded.profiles.first().endpoint)
    }

    @Test
    fun repository_crudAndSelectionFallbackWorks() {
        val store = InMemoryStore()
        val repo = ProxyConfigRepository.createForTest(store)

        // Starter templates should exist on first init.
        assertTrue(repo.currentState.profiles.isNotEmpty())
        val initialSelectedId = repo.currentState.selectedProfileId
        assertNotNull(initialSelectedId)

        // Adding a new profile by default does NOT overwrite the existing selection.
        val added = repo.upsertProfile(
            ProxyProfile(
                id = "custom-1",
                name = "Test Mac",
                host = "192.168.2.50",
                port = 8989,
                protocol = ProxyProtocol.SOCKS5,
            )
        )
        assertEquals(initialSelectedId, repo.currentState.selectedProfileId)
        assertEquals(added.id, repo.currentState.profiles.first().id)

        // Explicitly selecting the newly added profile updates selection.
        repo.selectProfile(added.id)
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

        // Deleting selected profile falls back to first remaining profile.
        reloaded.deleteProfile("custom-1")
        assertTrue(reloaded.currentState.profiles.none { it.id == "custom-1" })
        assertNotNull(reloaded.currentState.selectedProfileId)
    }

    @Test
    fun upsertProfile_addingFirstProfileWhenListEmpty_selectsNewProfile() {
        val store = InMemoryStore()
        val repo = ProxyConfigRepository.createForTest(store)

        // Delete all starter profiles so the list becomes empty.
        repo.currentState.profiles.map { it.id }.forEach { repo.deleteProfile(it) }
        assertTrue(repo.currentState.profiles.isEmpty())
        assertNull(repo.currentState.selectedProfileId)

        val first = repo.upsertProfile(
            ProxyProfile(
                id = "first-only",
                name = "First",
                host = "127.0.0.1",
                port = 9090,
            ),
            selectAfterSave = false,
        )
        assertEquals(first.id, repo.currentState.selectedProfileId)
        assertEquals(first.id, repo.currentState.selectedProfile?.id)
    }

    @Test
    fun upsertProfile_editingExistingProfile_preservesOrderAndSelection() {
        val store = InMemoryStore()
        val repo = ProxyConfigRepository.createForTest(store)

        val third = repo.upsertProfile(
            ProxyProfile(
                id = "p-third",
                name = "Third",
                host = "192.168.1.3",
                port = 8888,
            )
        )
        val originalOrder = repo.currentState.profiles.map { it.id }
        val originalSelected = repo.currentState.selectedProfileId

        // Edit the newly added (non-selected) profile in place.
        repo.upsertProfile(third.copy(name = "Third Renamed", port = 9999))

        assertEquals(originalOrder, repo.currentState.profiles.map { it.id })
        assertEquals(originalSelected, repo.currentState.selectedProfileId)
        assertEquals("Third Renamed", repo.currentState.profiles.first { it.id == "p-third" }.name)
        assertEquals(9999, repo.currentState.profiles.first { it.id == "p-third" }.port)
    }

    @Test
    fun reorderProfiles_persistsOrderAndKeepsSelectionUnchanged() {
        val store = InMemoryStore()
        val repo = ProxyConfigRepository.createForTest(store)
        repo.upsertProfile(
            ProxyProfile(
                id = "p-extra",
                name = "Extra",
                host = "192.168.1.99",
                port = 9090,
            )
        )

        val beforeIds = repo.currentState.profiles.map { it.id }
        assertEquals(3, beforeIds.size)
        val selectedBefore = repo.currentState.selectedProfileId

        val reversedIds = beforeIds.reversed()
        repo.reorderProfiles(reversedIds)

        assertEquals(reversedIds, repo.currentState.profiles.map { it.id })
        assertEquals(selectedBefore, repo.currentState.selectedProfileId)

        // Verify persisted order survives repository recreation.
        val reloaded = ProxyConfigRepository.createForTest(store)
        assertEquals(reversedIds, reloaded.currentState.profiles.map { it.id })
        assertEquals(selectedBefore, reloaded.currentState.selectedProfileId)
    }

    @Test
    fun reorderProfiles_handlesDuplicateUnknownAndMissingIdsDefensively() {
        val store = InMemoryStore()
        val repo = ProxyConfigRepository.createForTest(store)
        repo.upsertProfile(
            ProxyProfile(
                id = "p-3",
                name = "P3",
                host = "10.0.0.3",
                port = 9090,
            )
        )
        val ids = repo.currentState.profiles.map { it.id }
        assertEquals(3, ids.size)

        // Pass unknown id, duplicate id, and omit the middle id; no profile should be dropped.
        repo.reorderProfiles(listOf("unknown-id", ids[2], ids[2]))

        val afterIds = repo.currentState.profiles.map { it.id }
        assertEquals(listOf(ids[2], ids[0], ids[1]), afterIds)
    }
}
