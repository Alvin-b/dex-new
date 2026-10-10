package com.example.domain

enum class UserRole(val displayName: String) {
    ADMIN("Administrator"),
    SALES_MANAGER("Sales Manager"),
    SALES_REP("Sales Representative"),
    LOGISTICS_MANAGER("Logistics Manager"),
    FINANCE_MANAGER("Finance Manager");

    val isCommissionEligible: Boolean
        get() = this != ADMIN && this != FINANCE_MANAGER

    val defaultCommissionPercent: Double
        get() = when (this) {
            SALES_REP -> 5.0
            SALES_MANAGER -> 2.0
            LOGISTICS_MANAGER -> 1.5
            ADMIN, FINANCE_MANAGER -> 0.0
        }

    val canImportManifest: Boolean
        get() = true

    val canTrackPackage: Boolean
        get() = this != FINANCE_MANAGER

    val canAccessCommissions: Boolean
        get() = this != FINANCE_MANAGER

    val roleKey: String
        get() = when (this) {
            ADMIN -> "admin"
            SALES_MANAGER -> "sales_manager"
            SALES_REP -> "sales_rep"
            LOGISTICS_MANAGER -> "logistics_manager"
            FINANCE_MANAGER -> "finance_manager"
        }

    companion object {
        fun fromString(role: String?): UserRole {
            val normalized = role?.lowercase()?.trim()?.replace(" ", "_") ?: ""
            return when {
                normalized.contains("admin") -> ADMIN
                normalized.contains("sales_mgr") || normalized.contains("sales_manager") -> SALES_MANAGER
                normalized.contains("sales") || normalized.contains("rep") -> SALES_REP
                normalized.contains("logistics") -> LOGISTICS_MANAGER
                normalized.contains("finance") -> FINANCE_MANAGER
                else -> SALES_REP
            }
        }
    }
}
