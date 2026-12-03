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

    @Provides
    @Singleton
    @DeviceIdentityStore
    fun provideDeviceIdentityStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("device_identity") }
}
