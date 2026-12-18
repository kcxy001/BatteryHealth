package com.abanana.abattery.data.di

import android.content.Context
import androidx.room.Room
import com.abanana.abattery.data.db.AppDatabase
import com.abanana.abattery.data.db.BatteryDao
import com.abanana.abattery.data.db.BatteryMigrations
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME)
            .addMigrations(BatteryMigrations.FROM_1_TO_2, BatteryMigrations.FROM_2_TO_3, BatteryMigrations.FROM_3_TO_4)
            .build()

    @Provides
    fun provideBatteryDao(database: AppDatabase): BatteryDao = database.batteryDao()
}
