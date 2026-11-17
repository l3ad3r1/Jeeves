package com.hermes.agent.di

import com.hermes.agent.data.hamobile.HaMobileHttp
import com.hermes.agent.data.hamobile.OkHttpHaMobileHttp
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Binds the Home Assistant mobile_app client's HTTP seam to its OkHttp implementation. */
@Module
@InstallIn(SingletonComponent::class)
abstract class HaMobileModule {
    @Binds abstract fun http(impl: OkHttpHaMobileHttp): HaMobileHttp
}
