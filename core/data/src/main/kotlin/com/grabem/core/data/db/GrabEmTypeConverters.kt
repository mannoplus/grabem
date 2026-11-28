package com.grabem.core.data.db

import androidx.room.TypeConverter
import com.grabem.core.domain.model.BatchStatus
import com.grabem.core.domain.model.CookieStatus
import com.grabem.core.domain.model.EngineUsed
import com.grabem.core.domain.model.ItemStatus
import com.grabem.core.domain.model.MediaType
import com.grabem.core.domain.model.Platform

class GrabEmTypeConverters {
    @TypeConverter fun fromPlatform(value: Platform): String = value.name
    @TypeConverter fun toPlatform(raw: String): Platform = Platform.valueOf(raw)

    @TypeConverter fun fromMediaType(value: MediaType): String = value.name
    @TypeConverter fun toMediaType(raw: String): MediaType = MediaType.valueOf(raw)

    @TypeConverter fun fromEngineUsed(value: EngineUsed): String = value.name
    @TypeConverter fun toEngineUsed(raw: String): EngineUsed = EngineUsed.valueOf(raw)

    @TypeConverter fun fromBatchStatus(value: BatchStatus): String = value.name
    @TypeConverter fun toBatchStatus(raw: String): BatchStatus = BatchStatus.valueOf(raw)

    @TypeConverter fun fromItemStatus(value: ItemStatus): String = value.name
    @TypeConverter fun toItemStatus(raw: String): ItemStatus = ItemStatus.valueOf(raw)

    @TypeConverter fun fromCookieStatus(value: CookieStatus): String = value.name
    @TypeConverter fun toCookieStatus(raw: String): CookieStatus = CookieStatus.valueOf(raw)
}
