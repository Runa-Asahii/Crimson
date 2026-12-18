package com.barroute.data.di

import android.content.Context
import androidx.room.Room
import com.barroute.data.db.BarRouteDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): BarRouteDatabase =
        Room.databaseBuilder(context, BarRouteDatabase::class.java, "bar-route.db").addMigrations(com.barroute.data.db.MIGRATION_1_2).build()
}
