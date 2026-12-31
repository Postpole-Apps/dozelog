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
import com.postpole.dozelog.ads.AdsPolicy
import com.postpole.dozelog.ads.AdsSdk
import com.postpole.dozelog.ads.ConsentClient
import com.postpole.dozelog.ads.GoogleAdsSdk
import com.postpole.dozelog.ads.ProPromptConfigSource
import com.postpole.dozelog.ads.ProPromptCoordinator
import com.postpole.dozelog.ads.ProPromptPolicy
import com.postpole.dozelog.ads.ProPromptStore
import com.postpole.dozelog.ads.PromptTriggers
import com.postpole.dozelog.ui.today.MinuteTicker
import com.postpole.dozelog.ui.today.TimeFormatProvider
import com.postpole.dozelog.ads.PromptStats
import com.postpole.dozelog.ads.RemoteAdsConfigSource
import com.postpole.dozelog.ads.RemoteProPromptConfigSource
import com.postpole.dozelog.ads.RunningTimerSource
import com.postpole.dozelog.ads.SessionTracker
import com.postpole.dozelog.ads.UmpConsentClient
import com.postpole.dozelog.billing.BillingGateway
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.PlayBillingGateway
import com.postpole.dozelog.data.AppDatabase
import com.postpole.dozelog.data.DatabaseHealth
import com.postpole.dozelog.data.buildAppDatabase
import com.postpole.dozelog.data.EntryRepository
import com.postpole.dozelog.data.db.BabyDao
import com.postpole.dozelog.data.db.BackupDao
import com.postpole.dozelog.data.db.BreastSegmentDao
import com.postpole.dozelog.data.db.GrowthDao
import com.postpole.dozelog.data.db.LogEntryDao
import com.postpole.dozelog.data.db.PurgeDao
import com.postpole.dozelog.data.db.WipeDao
import com.postpole.dozelog.data.id.DeviceIdentityStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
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
        buildAppDatabase(context, DB_NAME)

    private const val DB_NAME = "dozelog.db"

    @Provides
    @Singleton
    fun provideDatabaseHealth(
        @ApplicationContext context: Context,
        db: AppDatabase,
        telemetry: Telemetry,
    ): DatabaseHealth = DatabaseHealth(db, context.getDatabasePath(DB_NAME), telemetry)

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
    fun provideBackupDao(db: AppDatabase): BackupDao = db.backupDao()

    @Provides
    fun provideDataEraser(impl: com.postpole.dozelog.data.AppDataEraser): com.postpole.dozelog.data.DataEraser = impl

    @Provides
    fun provideAppAuthenticator(
        impl: com.postpole.dozelog.applock.BiometricAuthenticator,
    ): com.postpole.dozelog.applock.AppAuthenticator = impl

    @Provides
    fun provideWipeDao(db: AppDatabase): WipeDao = db.wipeDao()

    @Provides
    fun provideClock(): Clock = Clock.systemUTC()

    @Provides
    fun provideZoneId(): ZoneId = ZoneId.systemDefault()

    @Provides
    fun provideInstallTimeSource(
        impl: com.postpole.dozelog.ui.today.PackageInstallTimeSource,
    ): com.postpole.dozelog.ui.today.InstallTimeSource = impl

    @Provides
    fun provideWidgetPlacement(
        impl: com.postpole.dozelog.widget.SystemWidgetPlacement,
    ): com.postpole.dozelog.widget.WidgetPlacement = impl

    /** The device locale at the time it is asked for (Setup unit prefill). */
    @Provides
    fun provideLocale(): java.util.Locale = java.util.Locale.getDefault()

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
    fun provideAdsConfigSource(@ApplicationContext context: Context): AdsConfigSource = RemoteAdsConfigSource(context)

    @Provides
    fun provideRunningTimerSource(entries: EntryRepository): RunningTimerSource =
        RunningTimerSource(entries::observeAnyRunning)

    /** Uses the zone the device has at evaluation time, so travel and zone changes are picked up. */
    @Provides
    @Singleton
    fun provideAdsPolicy(clock: Clock): AdsPolicy = AdsPolicy(clock)

    @Provides
    @Singleton
    fun provideSessionTracker(dataStore: DataStore<Preferences>, clock: Clock): SessionTracker =
        SessionTracker(dataStore, clock)

    @Provides
    @Singleton
    fun provideProPromptStore(dataStore: DataStore<Preferences>): ProPromptStore = ProPromptStore(dataStore)

    @Provides
    @Singleton
    fun provideProPromptPolicy(clock: Clock): ProPromptPolicy = ProPromptPolicy(clock)

    @Provides
    @Singleton
    fun provideProPromptConfigSource(@ApplicationContext context: Context): ProPromptConfigSource =
        RemoteProPromptConfigSource(context)

    @Provides
    @Singleton
    fun providePromptStats(entries: EntryRepository): PromptStats = object : PromptStats {
        override suspend fun activeEntryCount(): Int = entries.countAllActive().first()

        override suspend fun daysWithEntries(): Int = entries.countDaysWithEntries(ZoneId.systemDefault())
    }

    @Provides
    @Singleton
    fun provideProPromptCoordinator(
        store: ProPromptStore,
        policy: ProPromptPolicy,
        config: ProPromptConfigSource,
        session: SessionTracker,
        billing: BillingRepository,
        timers: RunningTimerSource,
        stats: PromptStats,
        telemetry: Telemetry,
        clock: Clock,
    ): ProPromptCoordinator = ProPromptCoordinator(
        store = store,
        policy = policy,
        configSource = config,
        session = session,
        entitlements = billing.entitlements,
        timers = timers,
        stats = stats,
        telemetry = telemetry,
        clock = clock,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    @Provides
    fun providePromptTriggers(coordinator: ProPromptCoordinator): PromptTriggers = coordinator

    @Provides
    fun provideTimeFormatProvider(@ApplicationContext context: Context): TimeFormatProvider =
        TimeFormatProvider { android.text.format.DateFormat.is24HourFormat(context) }

    @Provides
    fun provideCsvExporter(service: com.postpole.dozelog.export.ExportService): com.postpole.dozelog.export.CsvExporter = service

    @Provides
    fun provideReportGenerator(
        service: com.postpole.dozelog.report.ReportService,
    ): com.postpole.dozelog.report.ReportGenerator = service

    @Provides
    fun provideBackupFolder(impl: com.postpole.dozelog.autobackup.SafBackupFolder): com.postpole.dozelog.autobackup.BackupFolder = impl

    @Provides
    fun provideBackupExporter(
        impl: com.postpole.dozelog.autobackup.RepositoryBackupExporter,
    ): com.postpole.dozelog.autobackup.BackupExporter = impl

    @Provides
    fun provideAutoBackupScheduler(
        impl: com.postpole.dozelog.autobackup.WorkManagerAutoBackupScheduler,
    ): com.postpole.dozelog.autobackup.AutoBackupScheduler = impl

    @Provides
    fun provideFolderPermissions(
        impl: com.postpole.dozelog.autobackup.ContentResolverFolderPermissions,
    ): com.postpole.dozelog.autobackup.FolderPermissions = impl

    @Provides
    fun provideBackupStreams(
        streams: com.postpole.dozelog.data.ContentResolverBackupStreams,
    ): com.postpole.dozelog.data.BackupStreams = streams

    @Provides
    fun provideMinuteTicker(clock: Clock): MinuteTicker = MinuteTicker.system(clock)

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
