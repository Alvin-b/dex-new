package com.example.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.DexRepository
import com.example.domain.CreateEmployeeRequest
import com.example.domain.Employee
import com.example.domain.UserRole
import com.example.domain.UserSession
import com.example.ui.theme.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StaffScreen(
    session: UserSession,
    repository: DexRepository
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showCreateDialog by remember { mutableStateOf(false) }
    var employeeToDelete by remember { mutableStateOf<Employee?>(null) }
    var employeeToToggle by remember { mutableStateOf<Pair<Employee, Boolean>?>(null) }

    var fullNameInput by remember { mutableStateOf("") }
    var emailInput by remember { mutableStateOf("") }
    var phoneInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var selectedRoleKey by remember { mutableStateOf("sales_rep") }
    var commissionInput by remember { mutableStateOf("5.0") }

    var isSubmitting by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }
    var isToggling by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var staffList by remember { mutableStateOf<List<Employee>>(emptyList()) }

    val isAdmin = session.role == UserRole.ADMIN

    fun loadStaff() {
        scope.launch {
            isLoading = true
            errorMessage = null
            val result = repository.listEmployees()
            if (result.isSuccess) {
                staffList = result.getOrNull() ?: emptyList()
            } else {
                val err = result.exceptionOrNull()?.message ?: "Failed to load employees"
                errorMessage = err
                // If listEmployees fails, also try getEmployees() fallback
                staffList = repository.getEmployees()
            }
            isLoading = false
        }
    }

    LaunchedEffect(Unit) {
        loadStaff()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "DEX Staff & Access Control",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            "Official Admin Management API",
                            style = MaterialTheme.typography.bodySmall,
                            color = DexOrange
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { loadStaff() },
                        modifier = Modifier.testTag("refresh_staff_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = DexOrange)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = DexNavySurface,
                    titleContentColor = DexTextPrimary
                )
            )
        },
        floatingActionButton = {
            if (isAdmin) {
                FloatingActionButton(
                    onClick = {
                        fullNameInput = ""
                        emailInput = ""
                        phoneInput = ""
                        passwordInput = ""
                        selectedRoleKey = "sales_rep"
                        commissionInput = "5.0"
                        showCreateDialog = true
                    },
                    containerColor = DexOrange,
                    contentColor = DexNavyBackground,
                    modifier = Modifier.testTag("add_staff_fab")
                ) {
                    Icon(Icons.Default.PersonAdd, contentDescription = "Provision Staff")
                }
            }
        },
        containerColor = DexNavyBackground
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Stats summary
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DexNavySurface),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                "Logistics Personnel Roster",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = DexTextPrimary
                            )
                            Text(
                                "Nairobi & Guangzhou Operations",
                                style = MaterialTheme.typography.bodySmall,
                                color = DexTextSecondary
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                color = DexSuccess.copy(alpha = 0.18f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                val activeCount = staffList.count { it.isActive }
                                Text(
                                    text = "$activeCount Active",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = DexSuccess,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                            Surface(
                                color = DexOrange.copy(alpha = 0.18f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "${staffList.size} Total",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = DexOrange,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Error banner if any
            if (errorMessage != null) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = DexError.copy(alpha = 0.15f)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = DexError)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = DexError,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // Loading state
            if (isLoading && staffList.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(40.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = DexOrange)
                    }
                }
            }

            // Empty state
            if (!isLoading && staffList.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                Icons.Default.Group,
                                contentDescription = null,
                                tint = DexTextMuted,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "No staff accounts found",
                                style = MaterialTheme.typography.titleMedium,
                                color = DexTextSecondary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Tap '+' to provision new employees with specific operational roles",
                                style = MaterialTheme.typography.bodySmall,
                                color = DexTextMuted
                            )
                        }
                    }
                }
            }

            // Employee items
            items(staffList, key = { it.id.ifBlank { it.email ?: it.employeeCode } }) { emp ->
                val isSelf = emp.id == session.id || (emp.email != null && emp.email.equals(session.email, ignoreCase = true))

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("employee_card_${emp.id}"),
                    colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .background(DexNavySurfaceVariant, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (emp.role.contains("admin", ignoreCase = true)) Icons.Default.AdminPanelSettings else Icons.Default.Person,
                                        contentDescription = null,
                                        tint = if (emp.role.contains("admin", ignoreCase = true)) DexOrange else DexCyan
                                    )
                                }

                                Spacer(Modifier.width(12.dp))

                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = emp.name,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                            color = DexTextPrimary
                                        )
                                        if (isSelf) {
                                            Spacer(Modifier.width(6.dp))
                                            Surface(
                                                color = DexOrange.copy(alpha = 0.2f),
                                                shape = RoundedCornerShape(4.dp)
                                            ) {
                                                Text(
                                                    "YOU",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = DexOrange,
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }

                                    if (!emp.email.isNullOrBlank()) {
                                        Text(
                                            text = emp.email,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = DexTextSecondary
                                        )
                                    }
                                }
                            }

                            // Employee Code Badge
                            if (emp.employeeCode.isNotBlank()) {
                                Surface(
                                    color = DexOrange.copy(alpha = 0.15f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = emp.employeeCode,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = DexOrange,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        Divider(color = DexNavyBorder.copy(alpha = 0.5f), thickness = 0.5.dp)

                        // Info row: Role, Commission, Phone, Status
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Role chip
                                Surface(
                                    color = DexCyan.copy(alpha = 0.15f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = emp.role.replace("_", " ").uppercase(),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = DexCyan,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }

                                // Commission chip
                                if (emp.commissionPercentage > 0) {
                                    Surface(
                                        color = DexGold.copy(alpha = 0.15f),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = "${emp.commissionPercentage}% comm",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = DexGold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                        )
                                    }
                                }

                                if (!emp.phone.isNullOrBlank()) {
                                    Text(
                                        text = emp.phone,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = DexTextMuted
                                    )
                                }
                            }

                            // Actions: Active status toggle & Delete button for Admins
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                // Active status chip / switch
                                if (isAdmin && !isSelf && !emp.role.contains("admin", ignoreCase = true)) {
                                    Switch(
                                        checked = emp.isActive,
                                        onCheckedChange = { newStatus ->
                                            employeeToToggle = Pair(emp, newStatus)
                                        },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = DexSuccess,
                                            checkedTrackColor = DexSuccess.copy(alpha = 0.3f),
                                            uncheckedThumbColor = DexTextMuted,
                                            uncheckedTrackColor = DexNavySurfaceVariant
                                        ),
                                        modifier = Modifier.testTag("toggle_active_${emp.id}")
                                    )
                                } else {
                                    Surface(
                                        color = if (emp.isActive) DexSuccess.copy(alpha = 0.2f) else DexError.copy(alpha = 0.2f),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = if (emp.isActive) "ACTIVE" else "DISABLED",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = if (emp.isActive) DexSuccess else DexError,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                        )
                                    }
                                }

                                if (isAdmin && !isSelf) {
                                    IconButton(
                                        onClick = { employeeToDelete = emp },
                                        modifier = Modifier.testTag("delete_staff_${emp.id}")
                                    ) {
                                        Icon(
                                            Icons.Default.DeleteOutline,
                                            contentDescription = "Delete Staff",
                                            tint = DexError
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Provision New Staff Account Dialog
    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { if (!isSubmitting) showCreateDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.PersonAdd, contentDescription = null, tint = DexOrange)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Provision Staff Account",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = DexOrange
                    )
                }
            },
            text = {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        OutlinedTextField(
                            value = fullNameInput,
                            onValueChange = { fullNameInput = it },
                            label = { Text("Full Name *") },
                            placeholder = { Text("e.g. John Kamau") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = DexOrange,
                                unfocusedBorderColor = DexNavyBorder,
                                focusedTextColor = DexTextPrimary,
                                unfocusedTextColor = DexTextPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("staff_name_input")
                        )
                    }

                    item {
                        OutlinedTextField(
                            value = emailInput,
                            onValueChange = { emailInput = it },
                            label = { Text("Email Address *") },
                            placeholder = { Text("e.g. kamau@dexlogistics.com") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = DexOrange,
                                unfocusedBorderColor = DexNavyBorder,
                                focusedTextColor = DexTextPrimary,
                                unfocusedTextColor = DexTextPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("staff_email_input")
                        )
                    }

                    item {
                        OutlinedTextField(
                            value = phoneInput,
                            onValueChange = { phoneInput = it },
                            label = { Text("Phone Number") },
                            placeholder = { Text("+254 712 345 678") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = DexOrange,
                                unfocusedBorderColor = DexNavyBorder,
                                focusedTextColor = DexTextPrimary,
                                unfocusedTextColor = DexTextPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("staff_phone_input")
                        )
                    }

                    item {
                        OutlinedTextField(
                            value = passwordInput,
                            onValueChange = { passwordInput = it },
                            label = { Text("Initial Password * (min 8 chars)") },
                            singleLine = true,
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            trailingIcon = {
                                IconButton(onClick = { showPassword = !showPassword }) {
                                    Icon(
                                        if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = "Toggle password visibility",
                                        tint = DexTextSecondary
                                    )
                                }
                            },
                            supportingText = {
                                if (passwordInput.isNotEmpty() && passwordInput.length < 8) {
                                    Text("Password must be at least 8 characters", color = DexError)
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = DexOrange,
                                unfocusedBorderColor = DexNavyBorder,
                                focusedTextColor = DexTextPrimary,
                                unfocusedTextColor = DexTextPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("staff_password_input")
                        )
                    }

                    item {
                        Text(
                            "Role & Operational Permissions:",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = DexOrange
                        )
                    }

                    val roleOptions = listOf(
                        Triple("sales_rep", "Sales Representative", 5.0),
                        Triple("sales_manager", "Sales Manager", 2.0),
                        Triple("logistics_manager", "Logistics Manager", 1.5),
                        Triple("admin", "Administrator", 0.0)
                    )

                    roleOptions.forEach { (key, label, defaultComm) ->
                        item {
                            Card(
                                onClick = {
                                    selectedRoleKey = key
                                    commissionInput = defaultComm.toString()
                                },
                                colors = CardDefaults.cardColors(
                                    containerColor = if (selectedRoleKey == key) DexNavySurfaceVariant else DexNavyCard
                                ),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = selectedRoleKey == key,
                                        onClick = {
                                            selectedRoleKey = key
                                            commissionInput = defaultComm.toString()
                                        },
                                        colors = RadioButtonDefaults.colors(selectedColor = DexOrange)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text(label, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold), color = DexTextPrimary)
                                        Text("Standard commission: $defaultComm%", style = MaterialTheme.typography.labelSmall, color = DexTextMuted)
                                    }
                                }
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = commissionInput,
                            onValueChange = { commissionInput = it },
                            label = { Text("Commission Rate (%)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = DexOrange,
                                unfocusedBorderColor = DexNavyBorder,
                                focusedTextColor = DexTextPrimary,
                                unfocusedTextColor = DexTextPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("staff_commission_input")
                        )
                    }
                }
            },
            confirmButton = {
                val isFormValid = fullNameInput.isNotBlank() &&
                        emailInput.isNotBlank() &&
                        passwordInput.length >= 8 &&
                        !isSubmitting

                Button(
                    onClick = {
                        val commVal = commissionInput.toDoubleOrNull() ?: 0.0
                        val req = CreateEmployeeRequest(
                            fullName = fullNameInput.trim(),
                            email = emailInput.trim(),
                            password = passwordInput,
                            phone = phoneInput.trim().ifBlank { null },
                            role = selectedRoleKey,
                            commissionPercentage = commVal
                        )

                        scope.launch {
                            isSubmitting = true
                            val result = repository.createEmployee(req)
                            isSubmitting = false
                            if (result.isSuccess) {
                                val emp = result.getOrNull()
                                Toast.makeText(
                                    context,
                                    "Staff account created: ${emp?.name ?: fullNameInput} (${emp?.employeeCode.orEmpty()})",
                                    Toast.LENGTH_LONG
                                ).show()
                                showCreateDialog = false
                                fullNameInput = ""
                                emailInput = ""
                                phoneInput = ""
                                passwordInput = ""
                                loadStaff()
                            } else {
                                val err = result.exceptionOrNull()?.message ?: "Failed to create staff account"
                                Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = DexNavyBackground),
                    enabled = isFormValid,
                    modifier = Modifier.testTag("submit_create_staff_button")
                ) {
                    if (isSubmitting) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = DexNavyBackground)
                    } else {
                        Text("Create Employee", fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showCreateDialog = false },
                    enabled = !isSubmitting
                ) {
                    Text("Cancel", color = DexTextSecondary)
                }
            },
            containerColor = DexNavySurface
        )
    }

    // Delete Confirmation Dialog
    if (employeeToDelete != null) {
        val emp = employeeToDelete!!
        AlertDialog(
            onDismissRequest = { if (!isDeleting) employeeToDelete = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = DexError)
                    Spacer(Modifier.width(8.dp))
                    Text("Revoke Staff Access", color = DexError, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Are you sure you want to delete employee ${emp.name} (${emp.displayCode})?",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DexTextPrimary
                    )
                    Text(
                        "Their login access will be immediately revoked. Package tracking and transaction history will remain intact for reporting.",
                        style = MaterialTheme.typography.bodySmall,
                        color = DexTextSecondary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isDeleting = true
                            val result = repository.deleteEmployee(emp.id)
                            isDeleting = false
                            if (result.isSuccess) {
                                Toast.makeText(context, "Employee ${emp.name} removed", Toast.LENGTH_SHORT).show()
                                employeeToDelete = null
                                loadStaff()
                            } else {
                                val err = result.exceptionOrNull()?.message ?: "Failed to delete employee"
                                Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DexError, contentColor = Color.White),
                    enabled = !isDeleting,
                    modifier = Modifier.testTag("confirm_delete_staff_button")
                ) {
                    if (isDeleting) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White)
                    } else {
                        Text("Delete Account")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { employeeToDelete = null },
                    enabled = !isDeleting
                ) {
                    Text("Cancel", color = DexTextSecondary)
                }
            },
            containerColor = DexNavySurface
        )
    }

    // Toggle Active Status Dialog
    if (employeeToToggle != null) {
        val (emp, newActive) = employeeToToggle!!
        AlertDialog(
            onDismissRequest = { if (!isToggling) employeeToToggle = null },
            title = {
                Text(
                    if (newActive) "Activate Account" else "Deactivate Account",
                    color = if (newActive) DexSuccess else DexError,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    if (newActive)
                        "Enable login access for ${emp.name} (${emp.displayCode})?"
                    else
                        "Suspend login access for ${emp.name} (${emp.displayCode})? They will not be able to log in until reactivated.",
                    color = DexTextPrimary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isToggling = true
                            val result = repository.setEmployeeActive(emp.id, newActive)
                            isToggling = false
                            if (result.isSuccess) {
                                Toast.makeText(
                                    context,
                                    "Staff ${if (newActive) "activated" else "deactivated"}",
                                    Toast.LENGTH_SHORT
                                ).show()
                                employeeToToggle = null
                                loadStaff()
                            } else {
                                val err = result.exceptionOrNull()?.message ?: "Failed to update status"
                                Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (newActive) DexSuccess else DexError,
                        contentColor = Color.White
                    ),
                    enabled = !isToggling
                ) {
                    if (isToggling) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White)
                    } else {
                        Text(if (newActive) "Activate" else "Deactivate")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { employeeToToggle = null },
                    enabled = !isToggling
                ) {
                    Text("Cancel", color = DexTextSecondary)
                }
            },
            containerColor = DexNavySurface
        )
    }
}
