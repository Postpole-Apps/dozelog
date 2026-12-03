package com.postpole.dozelog.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.postpole.dozelog.analytics.Analytics
import com.postpole.dozelog.analytics.createAnalytics
import com.postpole.dozelog.review.ReviewPolicy
import com.postpole.dozelog.review.ReviewPrompter
import com.postpole.dozelog.billing.BillingGateway
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.PlayBillingGateway
import com.postpole.dozelog.data.AppDatabase
import com.postpole.dozelog.data.BabyRepository
import com.postpole.dozelog.data.DATABASE_NAME
import com.postpole.dozelog.data.EntryRepository
import com.postpole.dozelog.data.GrowthRepository
import com.postpole.dozelog.data.PurgeJob
import com.postpole.dozelog.data.Transactor
import com.postpole.dozelog.data.db.BabyDao
import com.postpole.dozelog.data.db.EntryDao
import com.postpole.dozelog.data.db.GrowthDao
import com.postpole.dozelog.data.db.PurgeDao
import com.postpole.dozelog.data.id.DEVICE_IDENTITY_FILE
import com.postpole.dozelog.data.id.DeviceIdProvider
import com.postpole.dozelog.data.id.DeviceIdentityStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.time.Clock
import java.time.ZoneId
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, DATABASE_NAME).build()

    @Provides
    fun provideBabyDao(db: AppDatabase): BabyDao = db.babyDao()

    @Provides
    fun provideEntryDao(db: AppDatabase): EntryDao = db.entryDao()

    @Provides
    fun provideGrowthDao(db: AppDatabase): GrowthDao = db.growthDao()

    @Provides
    fun providePurgeDao(db: AppDatabase): PurgeDao = db.purgeDao()

    @Provides
    @Singleton
    fun provideClock(): Clock = Clock.systemUTC()

    @Provides
    fun provideZoneId(): ZoneId = ZoneId.systemDefault()

    @Provides
    @Singleton
    fun provideTransactor(db: AppDatabase): Transactor = Transactor(db)

    @Provides
    @Singleton
    @DeviceIdentityStore
    fun provideDeviceIdentityStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile(DEVICE_IDENTITY_FILE) }

    @Provides
    @Singleton
    fun provideDeviceIdProvider(@DeviceIdentityStore store: DataStore<Preferences>): DeviceIdProvider =
        DeviceIdProvider(store)

    @Provides
    @Singleton
    fun provideBabyRepository(
        babies: BabyDao,
        entries: EntryDao,
        growth: GrowthDao,
        transactor: Transactor,
        deviceIds: DeviceIdProvider,
        clock: Clock,
    ): BabyRepository = BabyRepository(babies, entries, growth, transactor, deviceIds, clock)

    @Provides
    @Singleton
    fun provideEntryRepository(
        entries: EntryDao,
        transactor: Transactor,
        deviceIds: DeviceIdProvider,
        clock: Clock,
    ): EntryRepository = EntryRepository(entries, transactor, deviceIds, clock)

    @Provides
    @Singleton
    fun provideGrowthRepository(
        growth: GrowthDao,
        transactor: Transactor,
        deviceIds: DeviceIdProvider,
        clock: Clock,
    ): GrowthRepository = GrowthRepository(growth, transactor, deviceIds, clock)

    @Provides
    @Singleton
    fun providePurgeJob(
        dao: PurgeDao,
        transactor: Transactor,
        settings: DataStore<Preferences>,
    ): PurgeJob = PurgeJob(dao, transactor, settings)

    @Provides
    @Singleton
    fun provideBillingGateway(@ApplicationContext context: Context): BillingGateway =
        PlayBillingGateway(context)

    @Provides
    @Singleton
    fun provideBillingRepository(
        gateway: BillingGateway,
        dataStore: DataStore<Preferences>,
        analytics: Analytics,
    ): BillingRepository = BillingRepository(
        gateway = gateway,
        dataStore = dataStore,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        analytics = analytics,
    )

    @Provides
    @Singleton
    fun provideAnalytics(@ApplicationContext context: Context): Analytics = createAnalytics(context)

    @Provides
    fun provideReviewPrompter(policy: ReviewPolicy): ReviewPrompter = policy

    @Provides
    @Singleton
    fun provideDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("settings") }
}
