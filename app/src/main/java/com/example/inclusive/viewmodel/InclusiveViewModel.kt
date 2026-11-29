package com.example.inclusive.viewmodel

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.inclusive.data.AppDatabase
import com.example.inclusive.data.firebase.FirebaseService
import com.example.inclusive.model.*
import com.example.inclusive.pdf.PdfExportManager
import com.example.inclusive.pdf.ShareManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

class InclusiveViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getDatabase(application, viewModelScope)
    val firebaseService = FirebaseService(application)
    private val pdfExportManager = PdfExportManager(application)
    private val prefs: SharedPreferences = application.getSharedPreferences("AppSecurityPrefs", Context.MODE_PRIVATE)

    private val _currentRole = MutableStateFlow(UserRole.STUDENT)
    val currentRole: StateFlow<UserRole> = _currentRole.asStateFlow()

    private val _isAuthenticated = MutableStateFlow(firebaseService.currentUser != null)
    val isAuthenticated: StateFlow<Boolean> = _isAuthenticated.asStateFlow()

    // NUEVO ESTADO: PARA SABER SI ESTAMOS CARGANDO EL ROL
    private val _isLoadingRole = MutableStateFlow(firebaseService.currentUser != null)
    val isLoadingRole: StateFlow<Boolean> = _isLoadingRole.asStateFlow()

    private val _isDiscreetMode = MutableStateFlow(false)
    val isDiscreetMode: StateFlow<Boolean> = _isDiscreetMode.asStateFlow()

    private val _isLocked = MutableStateFlow(false)
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()

    private val _selectedCourseId = MutableStateFlow<String?>(null)
    val selectedCourseId: StateFlow<String?> = _selectedCourseId.asStateFlow()

    private val _lastExportedFile = MutableStateFlow<File?>(null)
    val lastExportedFile: StateFlow<File?> = _lastExportedFile.asStateFlow()

    private val _userMessage = MutableStateFlow<String?>(null)
    val userMessage: StateFlow<String?> = _userMessage.asStateFlow()

    private val _studentProfile = MutableStateFlow<StudentProfile?>(null)
    val studentProfile: StateFlow<StudentProfile?> = _studentProfile.asStateFlow()

    private val _courses = MutableStateFlow<List<Course>>(emptyList())
    val courses: StateFlow<List<Course>> = _courses.asStateFlow()

    private val _consents = MutableStateFlow<List<ConsentGrant>>(emptyList())
    val consents: StateFlow<List<ConsentGrant>> = _consents.asStateFlow()

    init {
        viewModelScope.launch {
            if (firebaseService.currentUser != null) {
                // VALIDAMOS EL ROL ANTES DE DIBUJAR NADA
                val role = firebaseService.getUserRole()
                _currentRole.value = role
                _isLocked.value = (role == UserRole.STUDENT) && hasPinConfigured()
                syncFromCloud()
            }
            // TERMINAMOS DE CARGAR EL ROL
            _isLoadingRole.value = false
        }
    }

    fun syncFromCloud() {
        viewModelScope.launch {
            if (_currentRole.value == UserRole.STUDENT) {
                val cloudProfile = firebaseService.getStudentProfile()
                if (cloudProfile != null) _studentProfile.value = cloudProfile
                _courses.value = firebaseService.getCoursesForStudent()
                loadStudentConsents()
            } else {
                loadTeacherConsents()
            }
        }
    }

    fun loadTeacherConsents() {
        viewModelScope.launch { _consents.value = firebaseService.getConsentsForTeacher() }
    }

    fun loadStudentConsents() {
        viewModelScope.launch { _consents.value = firebaseService.getConsentsForStudent() }
    }

    fun clearUserMessage() { _userMessage.value = null }
    fun setSnackbarMessage(message: String) { _userMessage.value = message }

    fun setAuthenticated(isAuth: Boolean, role: UserRole = UserRole.STUDENT) {
        _isAuthenticated.value = isAuth
        _currentRole.value = role

        // EL PIN SOLO SE APLICA SI EL ROL ES ESTUDIANTE
        _isLocked.value = isAuth && hasPinConfigured() && role == UserRole.STUDENT

        if (isAuth) {
            syncFromCloud()
            if (role == UserRole.TEACHER) loadTeacherConsents()
        }
    }

    fun signOut() {
        firebaseService.signOut()
        _isAuthenticated.value = false
        _currentRole.value = UserRole.STUDENT
        _studentProfile.value = null
        _consents.value = emptyList()
        _courses.value = emptyList()
        _isLocked.value = false
        _userMessage.value = "Sesión cerrada."
    }

    fun hasPinConfigured(): Boolean = prefs.contains("user_pin")
    fun saveNewPin(newPin: String) { prefs.edit().putString("user_pin", newPin).apply(); _isLocked.value = false; _userMessage.value = "PIN configurado." }

    fun toggleLock() {
        if (_currentRole.value == UserRole.STUDENT) {
            if (hasPinConfigured()) { _isLocked.value = !_isLocked.value }
            else { _userMessage.value = "Configure un PIN primero." }
        }
    }

    fun unlockWithPin(pin: String): Boolean {
        val savedPin = prefs.getString("user_pin", null)
        return if (pin == savedPin) { _isLocked.value = false; true } else false
    }

    fun toggleDiscreetMode() {
        if (_currentRole.value == UserRole.STUDENT) {
            _isDiscreetMode.value = !_isDiscreetMode.value
        }
    }

    fun selectCourse(courseId: String) { _selectedCourseId.value = courseId }

    fun addCustomCourse(code: String, name: String, teacherName: String, teacherEmail: String) {
        viewModelScope.launch {
            val teacherUid = "Kwtm1yJn88ZdhHnibkJgnIHSANE3"
            val newCourse = Course(
                id = "course_${System.currentTimeMillis()}", code = code, name = name,
                teacherId = teacherUid, teacherName = teacherName, semester = "2024-2", schedule = "Por definir"
            )
            val result = firebaseService.saveCourse(newCourse)
            result.onSuccess {
                _courses.value = _courses.value + newCourse
                _userMessage.value = "Materia agregada exitosamente."
            }.onFailure { _userMessage.value = "Error al guardar materia: ${it.localizedMessage}" }
        }
    }

    fun deleteCourse(courseId: String) {
        viewModelScope.launch {
            val result = firebaseService.deleteCourse(courseId)
            result.onSuccess {
                _courses.value = _courses.value.filter { it.id != courseId }
                _userMessage.value = "Materia eliminada."
            }.onFailure {
                _userMessage.value = "Error al eliminar: ${it.localizedMessage}"
            }
        }
    }

    fun saveFullStudentProfile(profile: StudentProfile) {
        viewModelScope.launch {
            val listaApoyosFinal = profile.accommodations.toMutableList()
            val comm = profile.communicationPreferences
            val emergencia = profile.emergencyProtocol

            if (comm.writtenInstructionsOnly) listaApoyosFinal.add(Accommodation("comm_1", "Instrucciones escritas preferidas", AccommodationCategory.COMMUNICATION, "Disminuye la saturación de la memoria de trabajo"))
            if (comm.discreetNotifications) listaApoyosFinal.add(Accommodation("comm_2", "Notificaciones discretas", AccommodationCategory.COMMUNICATION, "Comunicación individual o por el portal institucional"))
            if (comm.avoidPublicSinglingOut) listaApoyosFinal.add(Accommodation("comm_3", "Evitar señalamientos públicos", AccommodationCategory.COMMUNICATION, "No exponer al estudiante ante el grupo o anfiteatro"))
            if (comm.advanceNoticeOfChanges) listaApoyosFinal.add(Accommodation("comm_4", "Aviso anticipado de cambios", AccommodationCategory.COMMUNICATION, "Reduce la ansiedad ante modificaciones abruptas de itinerario"))

            if (emergencia.actionsToTake.any { it.contains("pausas", ignoreCase = true) }) listaApoyosFinal.add(Accommodation("strat_1", "Permitir pausas de regulación sensorial", AccommodationCategory.SENSORY_BREAKS, "Permite autorregularse fuera del aula cuando sea necesario"))
            if (emergencia.actionsToAvoid.any { it.contains("contacto físico", ignoreCase = true) }) listaApoyosFinal.add(Accommodation("strat_2", "Evitar contacto físico sin previo acuerdo", AccommodationCategory.CLASSROOM, "Respeto a los límites de espacio personal"))
            if (emergencia.actionsToTake.any { it.contains("retirarse", ignoreCase = true) }) listaApoyosFinal.add(Accommodation("strat_3", "Permitir retirarse si experimenta sobrecarga", AccommodationCategory.SENSORY_BREAKS, "Salida ágil sin exigir explicaciones públicas"))
            if (emergencia.actionsToAvoid.any { it.contains("levantar la voz", ignoreCase = true) }) listaApoyosFinal.add(Accommodation("strat_4", "Evitar levantar la voz", AccommodationCategory.COMMUNICATION, "El tono neutro fomenta la calma y seguridad"))

            val profileConApoyos = profile.copy(accommodations = listaApoyosFinal)
            _studentProfile.value = profileConApoyos

            val result = firebaseService.saveStudentProfile(profileConApoyos)
            result.onSuccess { _userMessage.value = "¡Perfil guardado exitosamente!" }
                .onFailure { _userMessage.value = "Error al guardar: ${it.localizedMessage}" }
        }
    }

    fun grantOrUpdateConsent(courseId: String, shareAccommodations: Boolean, shareComm: Boolean, shareEmergency: Boolean, shareDiagnosis: Boolean) {
        viewModelScope.launch {
            val course = _courses.value.find { it.id == courseId } ?: return@launch
            val profile = _studentProfile.value ?: return@launch
            val studentUid = firebaseService.currentUser?.uid ?: return@launch
            val teacherUid = course.teacherId
            val consentId = "consent_${studentUid}_${teacherUid}"

            val grant = ConsentGrant(
                id = consentId, studentId = studentUid, studentName = profile.fullName,
                teacherId = teacherUid, teacherName = course.teacherName, courseId = course.id,
                courseName = "${course.code} ${course.name}", academicTerm = course.semester,
                shareAccommodations = shareAccommodations, shareCommunicationPrefs = shareComm,
                shareEmergencyProtocol = shareEmergency, shareClinicalDiagnosis = shareDiagnosis,
                grantedAtMillis = System.currentTimeMillis(), expiresAtMillis = System.currentTimeMillis() + (120L * 24 * 60 * 60 * 1000),
                isRevoked = false
            )

            val result = firebaseService.saveConsentGrant(grant)
            result.onSuccess {
                loadStudentConsents()
                _userMessage.value = "Permisos actualizados."
            }.onFailure { _userMessage.value = "Error al guardar permisos: ${it.localizedMessage}" }
        }
    }

    fun revokeConsent(consentId: String) {
        viewModelScope.launch {
            val result = firebaseService.revokeConsent(consentId)
            result.onSuccess {
                loadStudentConsents()
                _userMessage.value = "Acceso revocado."
            }.onFailure { _userMessage.value = "Error al revocar: ${it.localizedMessage}" }
        }
    }

    fun exportAndSharePdf(context: Context, courseName: String, teacherName: String, shareViaWhatsApp: Boolean, targetProfile: StudentProfile? = null) {
        viewModelScope.launch {
            val profileToUse = targetProfile ?: _studentProfile.value ?: return@launch

            val calendar = java.util.Calendar.getInstance()
            calendar.add(java.util.Calendar.DAY_OF_YEAR, 180)
            val dateFormat = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
            val expireDate = dateFormat.format(calendar.time)

            val commPrefs = profileToUse.communicationPreferences
            val commList = mutableListOf<String>()
            if (commPrefs.writtenInstructionsOnly) commList.add("Instrucciones escritas preferidas sobre órdenes orales")
            if (commPrefs.discreetNotifications) commList.add("Notificaciones y retroalimentación discretas")
            if (commPrefs.avoidPublicSinglingOut) commList.add("Evitar señalamientos o llamadas de atención públicas")
            if (commPrefs.advanceNoticeOfChanges) commList.add("Aviso anticipado ante cambios importantes de temario o fechas")

            val file = pdfExportManager.generateClassroomSupportSheet(
                studentName = profileToUse.fullName, studentNumber = profileToUse.studentNumber,
                courseName = courseName, teacherName = teacherName, academicTerm = profileToUse.semester,
                accommodations = profileToUse.accommodations,
                communicationGuidelines = commList,
                emergencyProtocol = profileToUse.emergencyProtocol,
                disclosedDiagnosis = profileToUse.clinicalDetails?.conditionName,
                expiresAtDate = expireDate
            )
            _lastExportedFile.value = file
            if (shareViaWhatsApp) ShareManager.sharePdfViaShareSheet(context, file, courseName)
            else ShareManager.viewPdfDocument(context, file)
        }
    }

    fun addCustomAccommodation(title: String, category: AccommodationCategory, instruction: String) {
        viewModelScope.launch {
            val current = _studentProfile.value ?: return@launch
            val existingList = current.accommodations.toMutableList()
            existingList.add(Accommodation(id = "acc_${System.currentTimeMillis()}", title = title, category = category, instructionForTeacher = instruction, isMandatory = true))
            saveFullStudentProfile(current.copy(accommodations = existingList))
            _userMessage.value = "Apoyo agregado: $title"
        }
    }

    fun removeAccommodation(accId: String) {
        viewModelScope.launch {
            val current = _studentProfile.value ?: return@launch
            val updatedList = current.accommodations.filter { it.id != accId }
            saveFullStudentProfile(current.copy(accommodations = updatedList))
            _userMessage.value = "Apoyo eliminado."
        }
    }
}