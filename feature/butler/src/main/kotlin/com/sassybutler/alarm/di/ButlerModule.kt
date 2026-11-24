package com.sassybutler.alarm.di

import android.content.Context
import com.sassybutler.alarm.AlarmScheduler
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Contributes Sassy Butler's singletons to the host's single Hilt graph
 * (`HermesApp` is the only `@HiltAndroidApp`).
 *
 * Additive only: Butler's Activities and services keep constructing what they need
 * directly, so behaviour is unchanged. [AlarmScheduler] is bound so the Hermes agent
 * can inject it for the Phase 6 `set_alarm` tool.
 *
 * Deliberately NOT bound here:
 *  - `KittenEngine`. Its constructor reads the ONNX model via
 *    `context.assets.open(...).readBytes()` and builds an ORT session synchronously, so a
 *    `@Singleton @Provides` binding would load it on whatever thread first injected it —
 *    potentially the main thread. [ButlerSpeech] owns it and loads it lazily off the main thread.
 *  - `AlarmStore`. It is a stateless Kotlin `object` whose functions already take a
 *    `Context` parameter, so there is nothing to inject.
 */
@Module
@InstallIn(SingletonComponent::class)
object ButlerModule {

    @Provides
    @Singleton
    fun provideAlarmScheduler(@ApplicationContext context: Context): AlarmScheduler =
        AlarmScheduler(context)
}
