package com.example.inclusive.ui.screens

import android.content.Context
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inclusive.model.ConsentGrant
import com.example.inclusive.viewmodel.InclusiveViewModel
import kotlinx.coroutines.launch

@Composable
fun TeacherClassroomScreen(
    viewModel: InclusiveViewModel,
    consents: List<ConsentGrant>
) {
    val context = LocalContext.current
    var selectedConsentId by remember { mutableStateOf<String?>(null) }
    var expandedStudentProfile by remember { mutableStateOf<com.example.inclusive.model.StudentProfile?>(null) }

    // AQUI GUARDAMOS EL NOMBRE EN UN ESTADO PARA QUE SE ACTUALICE EN TIEMPO REAL
    var currentTeacherName by remember { mutableStateOf(viewModel.firebaseService.currentUser?.displayName ?: "Docente") }

    var showEditNameDialog by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(selectedConsentId) {
        if (selectedConsentId != null) {
            val consent = consents.find { it.id == selectedConsentId }
            if (consent != null) {
                expandedStudentProfile = viewModel.firebaseService.getStudentProfile(consent.studentId)
            }
        }
    }

    if (showEditNameDialog) {
        AlertDialog(
            onDismissRequest = { showEditNameDialog = false },
            title = { Text("Cambiar Nombre") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Nuevo Nombre") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) {
                        coroutineScope.launch {
                            viewModel.firebaseService.updateDisplayName(newName)
                            currentTeacherName = newName // <--- ACTUALIZAMOS LA PANTALLA AL INSTANTE
                            showEditNameDialog = false
                        }
                    }
                }) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { showEditNameDialog = false }) { Text("Cancelar") } }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item { Spacer(modifier = Modifier.height(4.dp)) }

        // Encabezado del Portal Docente
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "¡Bienvenido, $currentTeacherName!", // <--- USA LA VARIABLE DE ESTADO
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Aquí puedes ver lo que tus alumnos han compartido.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        // Botón para cambiar el nombre (el lápiz)
                        IconButton(onClick = {
                            newName = currentTeacherName
                            showEditNameDialog = true
                        }) {
                            Icon(Icons.Default.Edit, contentDescription = "Editar Nombre", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }

        if (consents.isEmpty()) {
            item { Text("Ningún alumno te ha compartido su perfil aún.", style = MaterialTheme.typography.bodyMedium) }
            return@LazyColumn
        }

        item {
            Text("Alumnos que te han compartido su perfil:", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
        }

        items(consents) { consent ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(consent.studentName, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                            Text("Materia: ${consent.courseName}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (consent.isRevoked) {
                            Surface(color = Color(0xFFFEE2E2), shape = RoundedCornerShape(8.dp)) {
                                Text("REVOCADO", color = Color(0xFFDC2626), modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall)
                            }
                        } else {
                            val isExpanded = selectedConsentId == consent.id
                            IconButton(onClick = { selectedConsentId = if (isExpanded) null else consent.id }) {
                                Icon(
                                    imageVector = if (isExpanded) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (isExpanded) "Ocultar detalles" else "Ver apoyos",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    // Ficha de Apoyos Activa
                    if (selectedConsentId == consent.id && expandedStudentProfile != null && !consent.isRevoked) {
                        val profile = expandedStudentProfile!!
                        Spacer(modifier = Modifier.height(12.dp))
                        HorizontalDivider()
                        Spacer(modifier = Modifier.height(12.dp))

                        Surface(color = Color(0xFFF1F5F9), shape = RoundedCornerShape(10.dp)) {
                            Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.VisibilityOff, contentDescription = null, tint = Color(0xFF475569), modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (consent.shareClinicalDiagnosis) "Diagnóstico autorizado: ${profile.clinicalDetails?.conditionName}"
                                    else "Diagnóstico reservado por el estudiante.",
                                    style = MaterialTheme.typography.bodySmall, color = Color(0xFF334155)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        if (consent.shareAccommodations) {
                            val groupedAccommodations = profile.accommodations.groupBy { it.category }
                            groupedAccommodations.forEach { (category, accList) ->
                                Text(
                                    text = category.label,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                                )
                                accList.forEach { acc ->
                                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF0F766E), modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column {
                                            Text(acc.title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                                            Text("Instrucción: ${acc.instructionForTeacher}", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        } else {
                            Text("El estudiante no autorizó la visualización de apoyos.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = { viewModel.exportAndSharePdf(context, consent.courseName, consent.teacherName, false, profile) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Descargar Ficha Completa (PDF)")
                        }
                    }
                }
            }
        }
    }
}