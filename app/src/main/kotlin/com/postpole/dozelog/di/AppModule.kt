package com.postpole.dozelog.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.telemetry.createTelemetry
import com.postpole.dozelog.review.ReviewPolicy
import com.postpole.dozelog.review.ReviewPrompter
import com.postpole.dozelog.ads.AdsConfigSource
import com.postpole.dozelog.ads.AdsController
import com.postpole.dozelog.ads.AdsPolicy
import com.postpole.dozelog.ads.AdsSdk
import com.postpole.dozelog.ads.ConsentClient
import com.postpole.dozelog.ads.ConsentManager
import com.postpole.dozelog.ads.GoogleAdsSdk
import com.postpole.dozelog.ads.InterstitialController
import com.postpole.dozelog.ads.InterstitialHistory
import com.postpole.dozelog.ads.SessionTracker
import com.postpole.dozelog.ads.TimerActivitySource
import com.postpole.dozelog.ads.UmpConsentClient
import com.postpole.dozelog.ads.createRemoteValues
import com.postpole.dozelog.data.EntryRepository
import com.postpole.dozelog.billing.BillingGateway
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.PlayBillingGateway
import com.postpole.dozelog.data.AppDatabase
import com.postpole.dozelog.data.db.BabyDao
import com.postpole.dozelog.data.db.BreastSegmentDao
import com.postpole.dozelog.data.db.GrowthDao
import com.postpole.dozelog.data.db.LogEntryDao
import com.postpole.dozelog.data.db.PurgeDao
import com.postpole.dozelog.data.id.DeviceIdentityStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.security.SecureRandom
import java.time.Clock
import java.time.ZoneId
import javax.inject.Singleton
import kotlin.random.Random
import kotlin.random.asKotlinRandom

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "dozelog.db").build()

    @Provides
    fun provideBabyDao(db: AppDatabase): BabyDao = db.babyDao()

    @Provides
    fun provideLogEntryDao(db: AppDatabase): LogEntryDao = db.logEntryDao()

    @Provides
    fun provideBreastSegmentDao(db: AppDatabase): BreastSegmentDao = db.breastSegmentDao()

    @Provides
    fun provideGrowthDao(db: AppDatabase): GrowthDao = db.growthDao()

    @Provides
    fun providePurgeDao(db: AppDatabase): PurgeDao = db.purgeDao()

    @Provides
    fun provideClock(): Clock = Clock.systemUTC()

    @Provides
    fun provideZoneId(): ZoneId = ZoneId.systemDefault()

    /** For ids from `newId(clock, random)`. */
    @Provides
    @Singleton
    fun provideRandom(): Random = SecureRandom().asKotlinRandom()

    @Provides
    @Singleton
    fun provideBillingGateway(@ApplicationContext context: Context): BillingGateway =
        PlayBillingGateway(context)

    @Provides
    @Singleton
    fun provideBillingRepository(
        gateway: BillingGateway,
        dataStore: DataStore<Preferences>,
        telemetry: Telemetry,
    ): BillingRepository = BillingRepository(
        gateway = gateway,
        dataStore = dataStore,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        telemetry = telemetry,
    )

    @Provides
    @Singleton
    fun provideAdsSdk(@ApplicationContext context: Context): AdsSdk = GoogleAdsSdk(context)

    @Provides
    @Singleton
    fun provideConsentClient(@ApplicationContext context: Context): ConsentClient = UmpConsentClient(context)

    @Provides
    @Singleton
    fun provideAdsConfigSource(@ApplicationContext context: Context): AdsConfigSource =
        AdsConfigSource(createRemoteValues(context), CoroutineScope(SupervisorJob() + Dispatchers.Default))

    @Provides
    @Singleton
    fun provideConsentManager(
        client: ConsentClient,
        sdk: AdsSdk,
        config: AdsConfigSource,
        telemetry: Telemetry,
    ): ConsentManager = ConsentManager(client, sdk, config, telemetry)

    @Provides
    @Singleton
    fun provideSessionTracker(dataStore: DataStore<Preferences>, clock: Clock): SessionTracker =
        SessionTracker(dataStore, clock, CoroutineScope(SupervisorJob() + Dispatchers.Default))

    @Provides
    @Singleton
    fun provideInterstitialHistory(dataStore: DataStore<Preferences>): InterstitialHistory =
        InterstitialHistory(dataStore)

    @Provides
    fun provideTimerActivitySource(entries: EntryRepository): TimerActivitySource =
        TimerActivitySource { entries.observeAnyRunning() }

    @Provides
    @Singleton
    fun provideAdsPolicy(clock: Clock): AdsPolicy = AdsPolicy(clock)

    @Provides
    @Singleton
    fun provideAdsController(
        billing: BillingRepository,
        consent: ConsentManager,
        config: AdsConfigSource,
        session: SessionTracker,
        timers: TimerActivitySource,
        history: InterstitialHistory,
        policy: AdsPolicy,
        clock: Clock,
    ): AdsController = AdsController(
        billing, consent, config, session, timers, history, policy, clock,
        CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    @Provides
    @Singleton
    fun provideInterstitialController(
        @ApplicationContext context: Context,
        ads: AdsController,
        clock: Clock,
    ): InterstitialController =
        InterstitialController(context, ads, clock, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))

    @Provides
    @Singleton
    fun provideTelemetry(@ApplicationContext context: Context): Telemetry = createTelemetry(context)

    @Provides
    fun provideReviewPrompter(policy: ReviewPolicy): ReviewPrompter = policy

    @Provides
    @Singleton
    fun provideDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("settings") }

    @Provides
    @Singleton
    @DeviceIdentityStore
    fun provideDeviceIdentityStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("device_identity") }
}
