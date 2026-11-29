package com.example.inclusive.data.firebase

import android.content.Context
import android.util.Log
import com.example.R
import com.example.inclusive.model.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.userProfileChangeRequest
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import java.util.UUID

class FirebaseService(private val context: Context) {

    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
    private val db: FirebaseFirestore by lazy {
        val dbId = context.getString(R.string.firestore_database_id)
        FirebaseFirestore.getInstance(dbId)
    }

    val currentUser: FirebaseUser? get() = auth.currentUser

    suspend fun getUserRole(uid: String? = currentUser?.uid): UserRole {
        val user = currentUser ?: return UserRole.STUDENT
        try {
            val tokenResult = user.getIdToken(false).await()
            val claimRole = tokenResult.claims["role"] as? String
            if (claimRole != null) {
                return if (claimRole.lowercase() == "teacher") UserRole.TEACHER else UserRole.STUDENT
            }
            val targetUid = uid ?: user.uid
            val userDoc = db.collection("users").document(targetUid).get().await()
            val docRole = userDoc.getString("role")
            if (docRole != null) {
                return if (docRole.lowercase() == "teacher") UserRole.TEACHER else UserRole.STUDENT
            }
        } catch (e: Exception) { Log.w("FirebaseService", "Error role: ${e.message}") }
        return UserRole.STUDENT
    }

    suspend fun registerUser(fullName: String, email: String, password: String, studentId: String?): Result<FirebaseUser> {
        return try {
            val authResult = auth.createUserWithEmailAndPassword(email.trim(), password).await()
            val user = authResult.user ?: throw IllegalStateException("Null user")
            val userRecord = hashMapOf(
                "id" to user.uid, "fullName" to fullName.trim(), "email" to email.trim(),
                "studentId" to (studentId?.trim() ?: ""), "role" to "student", "isApproved" to true,
                "createdAt" to FieldValue.serverTimestamp(), "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("users").document(user.uid).set(userRecord).await()
            Result.success(user)
        } catch (e: Exception) { Result.failure(e) }
    }

    suspend fun loginWithEmail(email: String, password: String): Result<UserRole> {
        return try {
            auth.signInWithEmailAndPassword(email.trim(), password).await()
            Result.success(getUserRole())
        } catch (e: Exception) { Result.failure(e) }
    }

    suspend fun sendPasswordReset(email: String): Result<Unit> {
        return try { auth.sendPasswordResetEmail(email.trim()).await(); Result.success(Unit) }
        catch (e: Exception) { Result.failure(e) }
    }

    fun signOut() { auth.signOut() }

    // --- ACTUALIZAR NOMBRE ---
    suspend fun updateDisplayName(newName: String) {
        try {
            currentUser?.updateProfile(userProfileChangeRequest { displayName = newName })?.await()
            currentUser?.uid?.let { uid ->
                db.collection("users").document(uid).update("fullName", newName).await()
            }
        } catch (e: Exception) {
            Log.e("FirebaseService", "Error updating name", e)
        }
    }

    // --- CURSOS ---
    suspend fun saveCourse(course: Course): Result<Unit> {
        return try {
            val payload = hashMapOf(
                "id" to course.id, "code" to course.code, "name" to course.name,
                "teacherId" to course.teacherId, "teacherName" to course.teacherName,
                "semester" to course.semester, "schedule" to course.schedule,
                "studentUid" to (currentUser?.uid ?: "")
            )
            db.collection("courses").document(course.id).set(payload).await()
            Result.success(Unit)
        } catch (e: Exception) { Result.failure(e) }
    }

    suspend fun deleteCourse(courseId: String): Result<Unit> {
        return try {
            db.collection("courses").document(courseId).delete().await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getCoursesForStudent(): List<Course> {
        val uid = currentUser?.uid ?: return emptyList()
        return try {
            val snapshot = db.collection("courses").whereEqualTo("studentUid", uid).get().await()
            snapshot.documents.mapNotNull { doc ->
                Course(
                    id = doc.getString("id") ?: doc.id, code = doc.getString("code") ?: "",
                    name = doc.getString("name") ?: "", teacherId = doc.getString("teacherId") ?: "",
                    teacherName = doc.getString("teacherName") ?: "", semester = doc.getString("semester") ?: "",
                    schedule = doc.getString("schedule") ?: ""
                )
            }
        } catch (e: Exception) { emptyList() }
    }

    // --- PERFIL ---
    suspend fun saveStudentProfile(profile: StudentProfile): Result<Unit> {
        val uid = currentUser?.uid ?: profile.id
        return try {
            val docRef = db.collection("studentProfiles").document(uid)
            val accommodationsList = profile.accommodations.map { acc ->
                mapOf("id" to acc.id, "title" to acc.title, "category" to acc.category.name, "instructionForTeacher" to acc.instructionForTeacher, "isMandatory" to acc.isMandatory)
            }
            val commPrefsMap = mapOf(
                "writtenInstructionsOnly" to profile.communicationPreferences.writtenInstructionsOnly, "discreetNotifications" to profile.communicationPreferences.discreetNotifications,
                "avoidPublicSinglingOut" to profile.communicationPreferences.avoidPublicSinglingOut, "advanceNoticeOfChanges" to profile.communicationPreferences.advanceNoticeOfChanges
            )
            val emergencyMap = mapOf(
                "triggerWarnings" to profile.emergencyProtocol.triggerWarnings, "actionsToTake" to profile.emergencyProtocol.actionsToTake,
                "actionsToAvoid" to profile.emergencyProtocol.actionsToAvoid, "emergencyContactName" to profile.emergencyProtocol.emergencyContactName,
                "emergencyContactPhone" to profile.emergencyProtocol.emergencyContactPhone, "counselorContact" to profile.emergencyProtocol.counselorContact
            )
            val sensitiveMap = mapOf(
                "conditionName" to (profile.clinicalDetails?.conditionName ?: ""), "isVerifiedByCounseling" to (profile.clinicalDetails?.isVerifiedByCounseling ?: false),
                "verifiedBy" to (profile.clinicalDetails?.verifiedBy ?: ""), "verificationTimestamp" to (profile.clinicalDetails?.verificationTimestamp ?: 0L)
            )
            val payload = hashMapOf(
                "id" to uid, "studentUid" to uid, "fullName" to profile.fullName, "studentNumber" to profile.studentNumber,
                "program" to profile.program, "semester" to profile.semester, "contactEmail" to profile.contactEmail,
                "contactPhone" to profile.contactPhone, "accommodations" to accommodationsList, "communicationPreferences" to commPrefsMap,
                "classroomStrategies" to profile.emergencyProtocol.actionsToTake, "emergencyInformation" to emergencyMap,
                "sensitiveInformation" to sensitiveMap, "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: Exception) { Result.failure(e) }
    }

    suspend fun getStudentProfile(studentUid: String? = currentUser?.uid): StudentProfile? {
        val uid = studentUid ?: currentUser?.uid ?: return null
        return try {
            val doc = db.collection("studentProfiles").document(uid).get().await()
            if (!doc.exists()) return null
            val accommodationsRaw = doc.get("accommodations") as? List<Map<String, Any>> ?: emptyList()
            val accommodations = accommodationsRaw.map { map ->
                val catName = map["category"] as? String ?: AccommodationCategory.CLASSROOM.name
                val cat = try { AccommodationCategory.valueOf(catName) } catch (e: Exception) { AccommodationCategory.CLASSROOM }
                Accommodation(id = map["id"] as? String ?: UUID.randomUUID().toString(), title = map["title"] as? String ?: "", category = cat, instructionForTeacher = map["instructionForTeacher"] as? String ?: "", isMandatory = map["isMandatory"] as? Boolean ?: true)
            }
            val commRaw = doc.get("communicationPreferences") as? Map<String, Any> ?: emptyMap()
            val commPrefs = CommunicationPreferences(
                writtenInstructionsOnly = commRaw["writtenInstructionsOnly"] as? Boolean ?: true, discreetNotifications = commRaw["discreetNotifications"] as? Boolean ?: true,
                avoidPublicSinglingOut = commRaw["avoidPublicSinglingOut"] as? Boolean ?: true, advanceNoticeOfChanges = commRaw["advanceNoticeOfChanges"] as? Boolean ?: true
            )
            val emergRaw = doc.get("emergencyInformation") as? Map<String, Any> ?: emptyMap()
            val emerg = EmergencyCrisisProtocol(
                triggerWarnings = (emergRaw["triggerWarnings"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                actionsToTake = (emergRaw["actionsToTake"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                actionsToAvoid = (emergRaw["actionsToAvoid"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                emergencyContactName = emergRaw["emergencyContactName"] as? String ?: "", emergencyContactPhone = emergRaw["emergencyContactPhone"] as? String ?: "", counselorContact = emergRaw["counselorContact"] as? String ?: ""
            )
            val sensitiveRaw = doc.get("sensitiveInformation") as? Map<String, Any> ?: emptyMap()
            val conditionName = sensitiveRaw["conditionName"] as? String
            val clinicalDetails = if (!conditionName.isNullOrBlank()) {
                ClinicalDetails(conditionName = conditionName, isVerifiedByCounseling = sensitiveRaw["isVerifiedByCounseling"] as? Boolean ?: false, verifiedBy = sensitiveRaw["verifiedBy"] as? String ?: "Student Wellbeing Center", verificationTimestamp = (sensitiveRaw["verificationTimestamp"] as? Number)?.toLong() ?: System.currentTimeMillis())
            } else null
            StudentProfile(id = uid, studentNumber = doc.getString("studentNumber") ?: "", fullName = doc.getString("fullName") ?: "", program = doc.getString("program") ?: "", semester = doc.getString("semester") ?: "", contactEmail = doc.getString("contactEmail") ?: "", contactPhone = doc.getString("contactPhone") ?: "", clinicalDetails = clinicalDetails, accommodations = accommodations, communicationPreferences = commPrefs, emergencyProtocol = emerg)
        } catch (e: Exception) { null }
    }

    // --- CONSENTIMIENTOS ---
    suspend fun saveConsentGrant(grant: ConsentGrant): Result<Unit> {
        return try {
            val docId = "consent_${grant.studentId}_${grant.teacherId}"
            val payload = hashMapOf(
                "id" to docId, "studentUid" to grant.studentId, "studentName" to grant.studentName,
                "teacherUid" to grant.teacherId, "teacherName" to grant.teacherName,
                "courseId" to grant.courseId, "courseName" to grant.courseName, "academicTerm" to grant.academicTerm,
                "shareAccommodations" to grant.shareAccommodations, "shareCommunicationPrefs" to grant.shareCommunicationPrefs,
                "shareEmergencyProtocol" to grant.shareEmergencyProtocol, "shareClinicalDiagnosis" to grant.shareClinicalDiagnosis,
                "isRevoked" to grant.isRevoked, "grantedAtMillis" to grant.grantedAtMillis,
                "expiresAtMillis" to grant.expiresAtMillis, "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("consents").document(docId).set(payload).await()
            Result.success(Unit)
        } catch (e: Exception) { Result.failure(e) }
    }

    suspend fun revokeConsent(consentId: String): Result<Unit> {
        return try {
            db.collection("consents").document(consentId).update(mapOf("isRevoked" to true, "updatedAt" to FieldValue.serverTimestamp())).await()
            Result.success(Unit)
        } catch (e: Exception) { Result.failure(e) }
    }

    suspend fun getConsentsForStudent(): List<ConsentGrant> {
        val uid = currentUser?.uid ?: return emptyList()
        return try {
            val snapshot = db.collection("consents").whereEqualTo("studentUid", uid).get().await()
            snapshot.documents.mapNotNull { doc -> parseConsent(doc) }
        } catch (e: Exception) { emptyList() }
    }

    suspend fun getConsentsForTeacher(): List<ConsentGrant> {
        val uid = currentUser?.uid ?: return emptyList()
        return try {
            val snapshot = db.collection("consents").whereEqualTo("teacherUid", uid).get().await()
            snapshot.documents.mapNotNull { doc -> parseConsent(doc) }
        } catch (e: Exception) { emptyList() }
    }

    private fun parseConsent(doc: com.google.firebase.firestore.DocumentSnapshot): ConsentGrant? {
        val id = doc.getString("id") ?: doc.id
        val sUid = doc.getString("studentUid") ?: return null
        return ConsentGrant(
            id = id, studentId = sUid, studentName = doc.getString("studentName") ?: "",
            teacherId = doc.getString("teacherUid") ?: "", teacherName = doc.getString("teacherName") ?: "",
            courseId = doc.getString("courseId") ?: "", courseName = doc.getString("courseName") ?: "",
            academicTerm = doc.getString("academicTerm") ?: "2026", shareAccommodations = doc.getBoolean("shareAccommodations") ?: true,
            shareCommunicationPrefs = doc.getBoolean("shareCommunicationPrefs") ?: true, shareEmergencyProtocol = doc.getBoolean("shareEmergencyProtocol") ?: false,
            shareClinicalDiagnosis = doc.getBoolean("shareClinicalDiagnosis") ?: false, grantedAtMillis = doc.getLong("grantedAtMillis") ?: System.currentTimeMillis(),
            expiresAtMillis = doc.getLong("expiresAtMillis") ?: (System.currentTimeMillis() + 100000000L), isRevoked = doc.getBoolean("isRevoked") ?: false
        )
    }

    // --- AUDITORÍA ---
    suspend fun logAuditEvent(action: AuditActionType, actorRole: UserRole, courseName: String, details: String, actorNameOverride: String? = null) {
        try {
            val actor = actorNameOverride ?: (currentUser?.displayName ?: currentUser?.email ?: "User")
            val logId = "audit_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
            val payload = hashMapOf(
                "id" to logId, "actorUid" to (currentUser?.uid ?: "system"), "actorName" to actor,
                "actorRole" to actorRole.name, "courseName" to courseName, "actionType" to action.name,
                "details" to details, "timestampMillis" to System.currentTimeMillis(), "timestamp" to FieldValue.serverTimestamp()
            )
            db.collection("auditLogs").document(logId).set(payload).await()
        } catch (e: Exception) { Log.w("FirebaseService", "Error audit: ${e.message}") }
    }
}