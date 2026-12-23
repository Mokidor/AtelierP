package com.mokidor.atelierp.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.mokidor.atelierp.data.local.dao.ComfyServerDao
import com.mokidor.atelierp.data.local.dao.DiscoverySiteDao
import com.mokidor.atelierp.data.local.dao.PromptDao
import com.mokidor.atelierp.data.local.dao.WorkflowTemplateDao
import com.mokidor.atelierp.data.local.entity.ComfyServerEntity
import com.mokidor.atelierp.data.local.entity.DiscoverySiteEntity
import com.mokidor.atelierp.data.local.entity.PromptEntity
import com.mokidor.atelierp.data.local.entity.PromptImageEntity
import com.mokidor.atelierp.data.local.entity.WorkflowTemplateEntity
import com.mokidor.atelierp.domain.model.AuthType
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.ServerCapabilities
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class AtelierTypeConverters {

    @TypeConverter
    fun fromStringList(value: List<String>?): String =
        json.encodeToString(value.orEmpty())

    @TypeConverter
    fun toStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<String>>(raw)
        }.getOrDefault(emptyList())
    }

    @TypeConverter
    fun fromLoraSpecList(value: List<LoraSpec>?): String =
        json.encodeToString(value.orEmpty())

    @TypeConverter
    fun toLoraSpecList(raw: String?): List<LoraSpec> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<LoraSpec>>(raw)
        }.getOrDefault(emptyList())
    }

    @TypeConverter
    fun fromPromptResourceList(value: List<PromptResource>?): String =
        encodePromptResources(value.orEmpty())

    @TypeConverter
    fun toPromptResourceList(raw: String?): List<PromptResource> =
        decodePromptResources(raw)

    @TypeConverter
    fun fromServerCapabilities(value: ServerCapabilities?): String =
        json.encodeToString(value ?: ServerCapabilities())

    @TypeConverter
    fun toServerCapabilities(raw: String?): ServerCapabilities {
        if (raw.isNullOrBlank()) return ServerCapabilities()
        return runCatching {
            json.decodeFromString<ServerCapabilities>(raw)
        }.getOrDefault(ServerCapabilities())
    }

    @TypeConverter
    fun fromAuthType(value: AuthType?): String =
        json.encodeToString(value ?: AuthType.NONE)

    @TypeConverter
    fun toAuthType(raw: String?): AuthType {
        if (raw.isNullOrBlank()) return AuthType.NONE
        val trimmed = raw.trim()
        return runCatching {
            json.decodeFromString<AuthType>(trimmed)
        }.getOrElse {
            val bare = trimmed.trim('"')
            AuthType.entries.firstOrNull { it.name.equals(bare, ignoreCase = true) } ?: AuthType.NONE
        }
    }

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            isLenient = true
            coerceInputValues = true
        }

        fun encodePromptResources(value: List<PromptResource>): String =
            json.encodeToString(value)

        fun decodePromptResources(raw: String?): List<PromptResource> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching {
                json.decodeFromString<List<PromptResource>>(raw)
            }.getOrDefault(emptyList())
        }
    }
}

@Database(
    entities = [
        PromptEntity::class,
        PromptImageEntity::class,
        ComfyServerEntity::class,
        DiscoverySiteEntity::class,
        WorkflowTemplateEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(AtelierTypeConverters::class)
abstract class AtelierDatabase : RoomDatabase() {

    abstract fun promptDao(): PromptDao
    abstract fun comfyServerDao(): ComfyServerDao
    abstract fun discoverySiteDao(): DiscoverySiteDao
    abstract fun workflowTemplateDao(): WorkflowTemplateDao

    companion object {
        const val DATABASE_NAME: String = "atelierp.db"

        fun create(context: Context): AtelierDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AtelierDatabase::class.java,
                DATABASE_NAME,
            )
                .fallbackToDestructiveMigrationOnDowngrade()
                .build()
    }
}
