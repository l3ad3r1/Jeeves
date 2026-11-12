package com.hermes.agent.di

import com.hermes.agent.data.presence.AndroidHaPresenceLink
import com.hermes.agent.data.presence.HaPresenceHttp
import com.hermes.agent.data.presence.HaPresenceLink
import com.hermes.agent.data.presence.HaPresenceReprobeScheduler
import com.hermes.agent.data.presence.HaTokenSource
import com.hermes.agent.data.presence.OkHttpHaPresenceHttp
import com.hermes.agent.data.presence.SettingsHaTokenSource
import com.hermes.agent.work.HaPresenceScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Binds the Home Assistant presence reporter's seams to their Android implementations. */
@Module
@InstallIn(SingletonComponent::class)
abstract class HaPresenceModule {
    @Binds abstract fun link(impl: AndroidHaPresenceLink): HaPresenceLink
    @Binds abstract fun http(impl: OkHttpHaPresenceHttp): HaPresenceHttp
    @Binds abstract fun tokens(impl: SettingsHaTokenSource): HaTokenSource
    @Binds abstract fun reprobe(impl: HaPresenceScheduler): HaPresenceReprobeScheduler
}
