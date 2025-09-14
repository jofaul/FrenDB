package com.github.frendb.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.github.frendb.model.Connection
import com.github.frendb.model.DuplicateEntity
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import com.github.frendb.model.User
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializer
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.uuid.Uuid


@Database(
    entities = [User::class, EntityType::class, Entity::class, Connection::class, DuplicateEntity::class],
    version = 1
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun entityDao(): EntityDao
    abstract fun entityTypeDao(): EntityTypeDao
    abstract fun connectionDao(): ConnectionDao
    abstract fun debugDao(): DebugDao
}

internal const val DATABASE_NAME = "frendb.db"

class Converters {
    @TypeConverter
    fun stringToUuid(value: String?): Uuid? {
        return value?.let { Uuid.parse(value) }
    }

    @TypeConverter
    fun uuidToString(uuid: Uuid?): String? {
        return uuid?.toString()
    }

    @TypeConverter
    fun stringToDate(value: String?): LocalDate? {
        return value?.let { LocalDate.parse(value) }
    }

    @TypeConverter
    fun dateToString(date: LocalDate?): String? {
        return date?.toString()
    }
}

@OptIn(ExperimentalSerializationApi::class)
@Serializer(forClass = LocalDate::class)
class LocalDateSerializer : KSerializer<LocalDate> {
    private val formatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    override fun serialize(encoder: Encoder, value: LocalDate) {
        encoder.encodeString(value.format(formatter))
    }

    override fun deserialize(decoder: Decoder): LocalDate {
        return LocalDate.parse(decoder.decodeString(), formatter)
    }
}