package com.defitracker.app.di

import android.content.Context
import com.defitracker.app.tradedesk.data.store.TradeConfigStore
import com.defitracker.app.tradedesk.domain.archive.TradeArchive
import com.defitracker.app.tradedesk.session.KeyStoreTradeBrokerGateway
import com.defitracker.app.tradedesk.session.TradeBrokerGateway
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton

// Inyeccion de la mesa de trading.
// (V) docs/TRADE_DESK.md §2: di/TradeModule.kt
@Module
@InstallIn(SingletonComponent::class)
object TradeModule {

    @Provides
    @Singleton
    fun provideTradeBrokerGateway(impl: KeyStoreTradeBrokerGateway): TradeBrokerGateway = impl

    // El archivo local de operaciones: mismo nombre que el del escritorio, en
    // filesDir para que el backup lo pueda copiar.
    @Provides
    @Singleton
    fun provideTradeArchive(@ApplicationContext context: Context): TradeArchive =
        TradeArchive(File(context.filesDir, "tradedesk/operaciones.json"))
}
