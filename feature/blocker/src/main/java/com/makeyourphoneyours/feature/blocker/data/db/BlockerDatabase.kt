package com.makeyourphoneyours.feature.blocker.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class BlockerTypeConverters {
    @TypeConverter
    fun fromTargetType(value: TargetType): String = value.name

    @TypeConverter
    fun toTargetType(raw: String): TargetType = TargetType.valueOf(raw)
}

@Database(
    entities = [
        BlockRuleEntity::class,
        RuleDayScheduleEntity::class,
        RuleTargetEntity::class,
        DailyUsageEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
@TypeConverters(BlockerTypeConverters::class)
abstract class BlockerDatabase : RoomDatabase() {
    abstract fun blockerDao(): BlockerDao
}
