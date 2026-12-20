package com.deezertui.android

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.deezertui.android.core.CoverArtLoader
import com.deezertui.android.core.DeezerApiClient
import com.deezertui.android.core.OfflineRepository
import com.deezertui.android.core.TokenStore
import com.deezertui.android.player.PlayerController

class DeezerApp : Application() {
    lateinit var tokenStore: TokenStore
        private set
    lateinit var apiClient: DeezerApiClient
        private set
    lateinit var offlineRepo: OfflineRepository
        private set
    lateinit var coverArtLoader: CoverArtLoader
        private set

    @OptIn(UnstableApi::class)
    lateinit var playerController: PlayerController
        private set

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        tokenStore = TokenStore(this)
        apiClient = DeezerApiClient()
        offlineRepo = OfflineRepository(this)
        coverArtLoader = CoverArtLoader(this)
        playerController = PlayerController(
            appContext = this,
            api = apiClient,
            offlineRepo = offlineRepo,
            coverArtLoader = coverArtLoader,
            tokenStore = tokenStore,
        )
    }
}
