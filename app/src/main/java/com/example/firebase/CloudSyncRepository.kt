package com.example.firebase

import android.content.Context
import com.example.R
import com.example.model.DevicePreferencesState
import com.example.model.PairedDeviceRecord
import com.example.model.SyncSettings
import com.example.model.TransportMode
import com.example.model.VolumeState
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

/**
 * Authenticated Firestore data layer for Fam Sound Tracker.
 * Always connects to the provisioned named database via R.string.firestore_database_id
 * and enforces strict 1:1 parity with firestore.rules.
 */
class CloudSyncRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(expectedUserId: String? = null): String {
        val uid = auth.currentUser?.uid
        check(!uid.isNullOrBlank()) { "User must be signed in with Google before accessing Firestore." }
        if (expectedUserId != null) {
            check(uid == expectedUserId) { "Signed-in user changed; refusing cross-user access." }
        }
        return uid
    }

    fun observeUserProfile(userId: String): Flow<UserAudioProfile?> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            UserAudioProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeSavedDevices(userId: String): Flow<List<SavedPairedDevice>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/devices"
        emitAll(
            db.collection("users").document(uid).collection("devices")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SavedPairedDevice::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun ensureUserProfile(
        userId: String,
        displayName: String,
        email: String?,
        prefs: DevicePreferencesState,
        sync: SyncSettings,
        volume: VolumeState
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid)
            val safeName = displayName.trim().take(80).ifBlank { "Studio User" }
            val safeEmail = email?.trim()?.take(160)?.takeIf { it.isNotBlank() }

            val existingSnap = docRef.get().await()
            if (!existingSnap.exists()) {
                val createMap = buildMap<String, Any> {
                    put("userId", uid)
                    put("displayName", safeName)
                    if (safeEmail != null) put("email", safeEmail)
                    put("preferredTransport", prefs.preferredTransport.name)
                    put("autoReconnect", prefs.autoReconnect)
                    put("autoPairWifi", prefs.autoPairWifi)
                    put("autoPairUsb", prefs.autoPairUsb)
                    put("autoRunOnInternet", prefs.autoRunOnInternet)
                    put("keepScreenAwake", prefs.keepScreenAwakeWhileStreaming)
                    put("batterySaverAudio", prefs.batterySaverAudioMode)
                    put("targetBufferMs", sync.targetBufferMs.coerceIn(10, 200).toLong())
                    put("latencyCalibrationMs", sync.latencyCalibrationMs.coerceIn(-200, 200).toLong())
                    put("adaptiveBuffering", sync.adaptiveBuffering)
                    put("driftCorrection", sync.driftCorrection)
                    put("lowLatencyMode", sync.lowLatencyMode)
                    put("useTcpAudioFallback", sync.useTcpAudioFallback)
                    put("laptopVolume", volume.laptopVolume.toDouble().coerceIn(0.0, 1.0))
                    put("androidVolume", volume.androidVolume.toDouble().coerceIn(0.0, 1.0))
                    put("linkVolumes", volume.linkVolumes)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(createMap).await()
            } else {
                val updateMap = buildMap<String, Any> {
                    put("displayName", safeName)
                    if (safeEmail != null) put("email", safeEmail)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.update(updateMap).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateDevicePreferences(
        userId: String,
        prefs: DevicePreferencesState
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid)
            docRef.update(
                mapOf(
                    "preferredTransport" to prefs.preferredTransport.name,
                    "autoReconnect" to prefs.autoReconnect,
                    "autoPairWifi" to prefs.autoPairWifi,
                    "autoPairUsb" to prefs.autoPairUsb,
                    "autoRunOnInternet" to prefs.autoRunOnInternet,
                    "keepScreenAwake" to prefs.keepScreenAwakeWhileStreaming,
                    "batterySaverAudio" to prefs.batterySaverAudioMode,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateSyncSettings(
        userId: String,
        sync: SyncSettings,
        batterySaverAudio: Boolean? = null
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid)
            val payload = buildMap<String, Any> {
                put("targetBufferMs", sync.targetBufferMs.coerceIn(10, 200).toLong())
                put("latencyCalibrationMs", sync.latencyCalibrationMs.coerceIn(-200, 200).toLong())
                put("adaptiveBuffering", sync.adaptiveBuffering)
                put("driftCorrection", sync.driftCorrection)
                put("lowLatencyMode", sync.lowLatencyMode)
                put("useTcpAudioFallback", sync.useTcpAudioFallback)
                if (batterySaverAudio != null) put("batterySaverAudio", batterySaverAudio)
                put("updatedAt", FieldValue.serverTimestamp())
            }
            docRef.update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateVolumeDefaults(
        userId: String,
        volume: VolumeState
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid)
            docRef.update(
                mapOf(
                    "laptopVolume" to volume.laptopVolume.toDouble().coerceIn(0.0, 1.0),
                    "androidVolume" to volume.androidVolume.toDouble().coerceIn(0.0, 1.0),
                    "linkVolumes" to volume.linkVolumes,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertPairedDevice(
        userId: String,
        record: PairedDeviceRecord
    ): Result<Unit> {
        val deviceId = buildSafeDeviceId(record.host, record.controlPort)
        val path = "users/$userId/devices/$deviceId"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid)
                .collection("devices").document(deviceId)

            val safeName = record.name.trim().take(100).ifBlank { "Paired Companion" }
            val safeHost = record.host.trim().take(128).ifBlank { "127.0.0.1" }
            val safeOs = record.os.trim().take(80).ifBlank { "Desktop" }
            val safeControlPort = record.controlPort.coerceIn(1, 65535).toLong()
            val safeUdpPort = record.udpPort.coerceIn(1, 65535).toLong()
            val safeTransport = TransportMode.entries
                .firstOrNull { it.name == record.lastTransport }?.name ?: TransportMode.WIFI.name

            val existingSnap = docRef.get().await()
            if (!existingSnap.exists()) {
                val createMap = mapOf(
                    "userId" to uid,
                    "name" to safeName,
                    "host" to safeHost,
                    "controlPort" to safeControlPort,
                    "udpPort" to safeUdpPort,
                    "os" to safeOs,
                    "lastTransport" to safeTransport,
                    "favorite" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(createMap).await()
            } else {
                docRef.update(
                    mapOf(
                        "name" to safeName,
                        "host" to safeHost,
                        "controlPort" to safeControlPort,
                        "udpPort" to safeUdpPort,
                        "os" to safeOs,
                        "lastTransport" to safeTransport,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleFavoriteDevice(
        userId: String,
        deviceId: String,
        favorite: Boolean
    ): Result<Unit> {
        val path = "users/$userId/devices/$deviceId"
        return try {
            val uid = requireUserId(userId)
            require(isValidDocumentId(deviceId)) { "Invalid device ID" }
            val docRef = db.collection("users").document(uid)
                .collection("devices").document(deviceId)
            docRef.update(
                mapOf(
                    "favorite" to favorite,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteSavedDevice(
        userId: String,
        deviceId: String
    ): Result<Unit> {
        val path = "users/$userId/devices/$deviceId"
        return try {
            val uid = requireUserId(userId)
            require(isValidDocumentId(deviceId)) { "Invalid device ID" }
            db.collection("users").document(uid)
                .collection("devices").document(deviceId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    companion object {
        private val VALID_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]+$")

        fun isValidDocumentId(id: String): Boolean =
            id.isNotEmpty() && id.length <= 128 && VALID_ID_REGEX.matches(id)

        fun buildSafeDeviceId(host: String, controlPort: Int): String {
            val sanitized = "${host.trim()}_${controlPort.coerceIn(1, 65535)}"
                .replace(Regex("[^a-zA-Z0-9_-]"), "_")
                .trim('_')
                .take(100)
            return sanitized.ifBlank { "device_$controlPort" }
        }
    }
}
