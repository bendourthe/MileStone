package com.bendourthe.milestone.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.DeleteColumn
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        LoyaltyAccountEntity::class,
        BalanceSnapshotEntity::class,
        CardEntity::class,
        BenefitEntity::class,
        ReminderRecordEntity::class,
        ConnectionEntity::class,
        CardCoverageEntity::class,
        OfferCardSourceEntity::class,
        MerchantOfferEntity::class,
        OfferSnapshotEntity::class,
        OfferAdditionEntity::class,
        OfferSourcePresenceEntity::class,
        OfferAutomationStateEntity::class,
        OfferCardControlEntity::class,
        OfferActionWorkEntity::class,
        OfferCampaignReservationEntity::class,
        ManualCardEntity::class,
        OwnedCardAssumptionEntity::class,
        BenefitTermsEntity::class,
    ],
    version = 12,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2, spec = MileStoneDatabase.RemoveManualEntry::class),
        // Version 3 adds the cards, benefits, and benefit_reminders tables; v0.1 tables are untouched.
        AutoMigration(from = 2, to = 3),
        // Version 4 preserves every row and adds a successful-write generation for freshness binding.
        AutoMigration(from = 3, to = 4),
        // Offers source aliases reference existing coverage; no existing card or Benefits row changes.
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        // Version 10 adds the manual wallet tables (ADR-0011); no existing table or row changes.
        AutoMigration(from = 9, to = 10),
        // Version 11 adds sign-in stop state and counters to loyalty_accounts (ADR-0012); existing rows get defaults.
        AutoMigration(from = 10, to = 11),
        // Version 12 adds the benefit_terms table (v0.10.0 Phase 5); no existing table or row changes.
        AutoMigration(from = 11, to = 12),
    ],
)
abstract class MileStoneDatabase : RoomDatabase() {
    abstract fun loyaltyDao(): LoyaltyDao

    abstract fun cardDao(): CardDao

    abstract fun offerCardLinkDao(): OfferCardLinkDao
    abstract fun offerActionDao(): OfferActionDao
    abstract fun offersDao(): OffersDao
    abstract fun manualWalletDao(): ManualWalletDao

    abstract fun benefitTermsDao(): BenefitTermsDao

    /** Version 2 drops manual entry (ADR-0003): hand-typed balances and their history rows are cleared. */
    @DeleteColumn(tableName = "loyalty_accounts", columnName = "lastManualEditEpochMs")
    class RemoveManualEntry : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) {
            db.execSQL("DELETE FROM balance_snapshots WHERE origin = 'MANUAL'")
            db.execSQL(
                "UPDATE loyalty_accounts SET balance = NULL, balanceOrigin = NULL, lastUpdatedEpochMs = NULL WHERE balanceOrigin = 'MANUAL'",
            )
            db.execSQL("UPDATE loyalty_accounts SET status = 'UNSUPPORTED' WHERE status = 'MANUAL_ONLY'")
        }
    }

    companion object {
        const val NAME = "milestone.db"

        fun create(context: Context): MileStoneDatabase =
            Room.databaseBuilder(context, MileStoneDatabase::class.java, NAME).addMigrations(MIGRATION_4_5).build()
    }
}
