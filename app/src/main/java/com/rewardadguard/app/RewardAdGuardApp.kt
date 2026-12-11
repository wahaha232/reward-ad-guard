package com.rewardadguard.app

import android.app.Application
import com.rewardadguard.app.data.RewardAdGuardDatabase
import com.rewardadguard.app.manager.AppManager
import com.rewardadguard.app.manager.EventLogger
import com.rewardadguard.app.manager.LogExporter
import com.rewardadguard.app.manager.MonitoringState
import com.rewardadguard.app.manager.RewardAppStore
import com.rewardadguard.app.manager.RewardAppsRepository
import com.rewardadguard.app.manager.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * Application entry point.
 *
 * Owns the long-lived singletons so that both the UI process and the
 * accessibility service share exactly one logger, one settings flow and one
 * monitoring snapshot.
 */
class RewardAdGuardApp : Application() {

    /** DI-lite container; deliberately no third party framework. */
    object Container {
        lateinit var app: RewardAdGuardApp
            private set

        val logger: EventLogger get() = app.logger
        val settingsRepository: SettingsRepository get() = app.settingsRepository
        val rewardAppStore: RewardAppStore get() = app.rewardAppStore
        val rewardAppsRepository: RewardAppsRepository get() = app.rewardAppsRepository
        val appManager: AppManager get() = app.appManager
        val logExporter: LogExporter get() = app.logExporter
        val database: RewardAdGuardDatabase get() = app.database

        fun install(application: RewardAdGuardApp) {
            app = application
        }
    }

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var rewardAppsRepository: RewardAppsRepository
        private set

    /**
     * The single in-memory source of truth for the monitored reward apps.
     *
     * The accessibility service must decide synchronously, on the event path,
     * whether the foreground package is monitored, so it reads a cached map
     * rather than doing I/O. That cache must be the *same* instance the UI
     * writes through, otherwise an app added or removed while the service is
     * running stays invisible to the guard until the service reconnects.
     */
    lateinit var rewardAppStore: RewardAppStore
        private set

    lateinit var logger: EventLogger
        private set

    lateinit var appManager: AppManager
        private set

    lateinit var logExporter: LogExporter
        private set

    /** Shared Room instance; the UI is the only place that queries it heavily. */
    val database: RewardAdGuardDatabase by lazy { RewardAdGuardDatabase.get(this) }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()

        // The collector's editable app list, read by CollectorProfiles.all.
        com.rewardadguard.app.collector.CustomApps.load(this)
        settingsRepository = SettingsRepository(this)
        appManager = AppManager(this)
        rewardAppStore = RewardAppStore(this)
        rewardAppsRepository = RewardAppsRepository(this, rewardAppStore, appManager)
        logExporter = LogExporter(this)

        // The logger resolves friendly labels through [AppManager], so it is built
        // once the manager exists; a single instance is shared by UI and service.
        logger = EventLogger(this, { MonitoringState.settings.value })

        Container.install(this)
        MonitoringState.markStart()

        // Any process start (an alarm, the user opening the app) re-arms the
        // check that rebinds a service the system killed (2026-12-11).
        com.rewardadguard.app.service.A11yWatchdog.schedule(
            this,
            com.rewardadguard.app.service.A11yWatchdog.FIRST_CHECK_MILLIS
        )

        // Keep the in-memory snapshot in sync with the persisted state so the UI
        // is correct even when the accessibility service is not running yet
        // (for example directly after a reboot).
        rewardAppsRepository.observeRewardApps()
            .onEach { apps -> MonitoringState.updateRewardApps(apps) }
            .launchIn(appScope)

        settingsRepository.settings
            .onEach { settings ->
                MonitoringState.updateSettings(settings)
                MonitoringState.update {
                    it.copy(
                        monitoringActive = settings.protectionEnabled,
                        protectionMode = settings.protectionMode
                    )
                }
            }
            .launchIn(appScope)
    }

    override fun onTerminate() {
        logger.close()
        appScope.cancel()
        super.onTerminate()
    }
}
