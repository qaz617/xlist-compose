package io.xlist.data.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.xlist.data.constants.PreviewTypes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.userDataStore: DataStore<Preferences> by preferencesDataStore("user_storage")

/**
 * 对应 Flutter 版 UserStorage（GetStorage 'UserStorage' 盒子）。
 * 当前登录会话：token / serverId / serverUrl。
 */
@Singleton
class UserStorage @Inject constructor(@dagger.hilt.android.qualifiers.ApplicationContext private val context: Context) {

    private object Keys {
        val ID = stringPreferencesKey("id")
        val TOKEN = stringPreferencesKey("token")
        val SERVER_ID = intPreferencesKey("serverId")
        val SERVER_URL = stringPreferencesKey("serverUrl")
    }

    val id: Flow<String> = context.userDataStore.data.map { it[Keys.ID] ?: "" }
    val token: Flow<String> = context.userDataStore.data.map { it[Keys.TOKEN] ?: "" }
    val serverId: Flow<Int> = context.userDataStore.data.map { it[Keys.SERVER_ID] ?: 0 }
    val serverUrl: Flow<String> = context.userDataStore.data.map { it[Keys.SERVER_URL] ?: "" }

    suspend fun currentToken(): String = token.first()
    suspend fun currentServerId(): Int = serverId.first()
    suspend fun currentServerUrl(): String = serverUrl.first()

    suspend fun setId(value: String) = context.userDataStore.edit { it[Keys.ID] = value }
    suspend fun setToken(value: String) = context.userDataStore.edit { it[Keys.TOKEN] = value }
    suspend fun setServerId(value: Int) = context.userDataStore.edit { it[Keys.SERVER_ID] = value }
    suspend fun setServerUrl(value: String) = context.userDataStore.edit { it[Keys.SERVER_URL] = value }
}

private val Context.preferencesDataStore: DataStore<Preferences> by preferencesDataStore("preferences_storage")

/**
 * 对应 Flutter 版 PreferencesStorage（GetStorage 'PreferencesStorage' 盒子）。
 * 键名与默认值逐字照搬。
 */
@Singleton
class PreferencesStorage @Inject constructor(@dagger.hilt.android.qualifiers.ApplicationContext private val context: Context) {

    private object Keys {
        val IS_FIRST_OPEN = stringPreferencesKey("isFirstOpen")
        val IS_AUTO_PLAY = stringPreferencesKey("isAutoPlay")
        val IS_BACKGROUND_PLAY = stringPreferencesKey("isBackgroundPlay")
        val IS_HARDWARE_DECODE = stringPreferencesKey("isHardwareDecode")
        val IS_SHOW_PREVIEW = stringPreferencesKey("isShowPreview")
        val IMAGE_SUPPORT_TYPES = stringSetPreferencesKey("imageSupportTypes")
        val VIDEO_SUPPORT_TYPES = stringSetPreferencesKey("videoSupportTypes")
        val AUDIO_SUPPORT_TYPES = stringSetPreferencesKey("audioSupportTypes")
        val DOCUMENT_SUPPORT_TYPES = stringSetPreferencesKey("documentSupportTypes")
        val SORT_TYPE = intPreferencesKey("sortType")
        val LAYOUT_TYPE = intPreferencesKey("layoutType")
        val PLAY_MODE = intPreferencesKey("playMode")
        val BACKUP_PATH = stringPreferencesKey("backupPath")
    }

    val isFirstOpen: Flow<Boolean> =
        context.preferencesDataStore.data.map { (it[Keys.IS_FIRST_OPEN] ?: "true") == "true" }
    val isAutoPlay: Flow<Boolean> =
        context.preferencesDataStore.data.map { (it[Keys.IS_AUTO_PLAY] ?: "true") == "true" }
    val isBackgroundPlay: Flow<Boolean> =
        context.preferencesDataStore.data.map { (it[Keys.IS_BACKGROUND_PLAY] ?: "true") == "true" }
    val isHardwareDecode: Flow<Boolean> =
        context.preferencesDataStore.data.map { (it[Keys.IS_HARDWARE_DECODE] ?: "true") == "true" }
    val isShowPreview: Flow<Boolean> =
        context.preferencesDataStore.data.map { (it[Keys.IS_SHOW_PREVIEW] ?: "true") == "true" }

    val imageSupportTypes: Flow<Set<String>> = context.preferencesDataStore.data.map {
        it[Keys.IMAGE_SUPPORT_TYPES] ?: PreviewTypes.IMAGE
    }
    val videoSupportTypes: Flow<Set<String>> = context.preferencesDataStore.data.map {
        it[Keys.VIDEO_SUPPORT_TYPES] ?: PreviewTypes.VIDEO
    }
    val audioSupportTypes: Flow<Set<String>> = context.preferencesDataStore.data.map {
        it[Keys.AUDIO_SUPPORT_TYPES] ?: PreviewTypes.AUDIO
    }
    val documentSupportTypes: Flow<Set<String>> = context.preferencesDataStore.data.map {
        it[Keys.DOCUMENT_SUPPORT_TYPES] ?: PreviewTypes.DOCUMENT
    }

    val sortType: Flow<Int> = context.preferencesDataStore.data.map { it[Keys.SORT_TYPE] ?: 0 }
    val layoutType: Flow<Int> = context.preferencesDataStore.data.map { it[Keys.LAYOUT_TYPE] ?: 0 }
    val playMode: Flow<Int> = context.preferencesDataStore.data.map { it[Keys.PLAY_MODE] ?: 0 }
    val backupPath: Flow<String> =
        context.preferencesDataStore.data.map { it[Keys.BACKUP_PATH] ?: "/xlist_backup" }

    suspend fun setFirstOpen(value: Boolean) =
        context.preferencesDataStore.edit { it[Keys.IS_FIRST_OPEN] = value.toString() }
    suspend fun setAutoPlay(value: Boolean) =
        context.preferencesDataStore.edit { it[Keys.IS_AUTO_PLAY] = value.toString() }
    suspend fun setBackgroundPlay(value: Boolean) =
        context.preferencesDataStore.edit { it[Keys.IS_BACKGROUND_PLAY] = value.toString() }
    suspend fun setHardwareDecode(value: Boolean) =
        context.preferencesDataStore.edit { it[Keys.IS_HARDWARE_DECODE] = value.toString() }
    suspend fun setShowPreview(value: Boolean) =
        context.preferencesDataStore.edit { it[Keys.IS_SHOW_PREVIEW] = value.toString() }
    suspend fun setImageSupportTypes(value: Set<String>) =
        context.preferencesDataStore.edit { it[Keys.IMAGE_SUPPORT_TYPES] = value }
    suspend fun setVideoSupportTypes(value: Set<String>) =
        context.preferencesDataStore.edit { it[Keys.VIDEO_SUPPORT_TYPES] = value }
    suspend fun setAudioSupportTypes(value: Set<String>) =
        context.preferencesDataStore.edit { it[Keys.AUDIO_SUPPORT_TYPES] = value }
    suspend fun setDocumentSupportTypes(value: Set<String>) =
        context.preferencesDataStore.edit { it[Keys.DOCUMENT_SUPPORT_TYPES] = value }
    suspend fun setSortType(value: Int) =
        context.preferencesDataStore.edit { it[Keys.SORT_TYPE] = value }
    suspend fun setLayoutType(value: Int) =
        context.preferencesDataStore.edit { it[Keys.LAYOUT_TYPE] = value }
    suspend fun setPlayMode(value: Int) =
        context.preferencesDataStore.edit { it[Keys.PLAY_MODE] = value }
    suspend fun setBackupPath(value: String) =
        context.preferencesDataStore.edit { it[Keys.BACKUP_PATH] = value }
}
