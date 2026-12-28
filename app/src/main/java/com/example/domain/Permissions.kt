package com.example.domain

/**
 * Staff permission catalogs and defaults, mirrored from the desktop app
 * (desktop-renderer.ts). Permission rows live in public.staff_permissions as
 * { employee_id, permissions: { screens, actions, pages }, updated_at }.
 * screens/actions are the ALLOW list; pages keeps the legacy denial list for
 * older builds. Legacy denial-only rows are converted on read.
 */
data class PermissionGrant(
    val screens: List<String>,
    val actions: List<String>
) {
    fun canSee(screenId: String): Boolean = screenId in screens
    fun canDo(actionId: String): Boolean = actionId in actions
}

object PermissionCatalog {
    val SCREENS: List<Pair<String, String>> = listOf(
        "overview" to "Overview",
        "packages" to "Packages",
        "manifests" to "Import manifest",
        "overstayed" to "Overstayed",
        "reminders" to "Client reminders",
        "payments" to "Payments",
        "payment_control" to "Payment corrections",
        "release_queue" to "Release queue",
        "team_performance" to "Team performance",
        "my_commissions" to "My commissions",
        "announcements" to "Announcements",
        "finance_invoices" to "Invoices & billing",
        "finance_receivables" to "Receivables",
        "finance_expenses" to "Expenses",
        "finance_payables" to "Payables",
        "finance_profitability" to "Package profitability",
        "finance_tax" to "KRA & tax",
        "finance_reports" to "Finance reports",
        "staff" to "Staff & access",
        "commissions" to "Commissions",
        "audit" to "Audit log"
    )

    val ACTIONS: List<Pair<String, String>> = listOf(
        "link_payment" to "Link payments to packages",
        "link_staff" to "Link staff to packages",
        "add_payment" to "Upload payment evidence",
        "delete_payment" to "Delete payment evidence",
        "correct_payment" to "Correct or unlink payments",
        "release" to "Release packages",
        "location" to "Edit package location",
        "reminder" to "Send client reminders",
        "import" to "Register imported packages",
        "announce" to "Send announcements"
    )

    val SCREEN_IDS: List<String> = SCREENS.map { it.first }
    val ACTION_IDS: List<String> = ACTIONS.map { it.first }

    /** Desktop roleNav() lists (before the later nav layers are applied). */
    private val ROLE_NAV: Map<String, List<String>> = mapOf(
        "admin" to listOf("overview", "shipments", "manifests", "tracking", "payments", "staff", "commissions", "announcements", "audit"),
        "sales_rep" to listOf("overview", "my_packages", "tracking", "manifests", "reminders", "my_commissions", "announcements"),
        "sales_manager" to listOf("overview", "sales_packages", "tracking", "manifests", "team_performance", "commissions", "announcements"),
        "logistics_manager" to listOf("overview", "warehouse_packages", "tracking", "manifests", "payments", "release_queue", "announcements"),
        "finance_manager" to listOf("overview", "finance_invoices", "payments", "finance_receivables", "finance_expenses", "finance_payables", "finance_profitability", "finance_tax", "finance_reports", "manifests")
    )

    val ROLE_ACTIONS: Map<String, List<String>> = mapOf(
        "sales_rep" to listOf("link_staff", "reminder", "announce"),
        "sales_manager" to listOf("link_staff", "location", "reminder", "announce"),
        "logistics_manager" to listOf("link_payment", "add_payment", "delete_payment", "release", "location", "reminder", "announce")
    )

    private fun unify(id: String): String =
        if (id.matches(Regex("^(my|sales|warehouse)_packages$"))) "packages" else id

    /** Desktop defaultScreens(role): role nav unified, overstayed after packages. */
    fun defaultScreens(roleKey: String): List<String> {
        val ids = (ROLE_NAV[roleKey] ?: ROLE_NAV["sales_rep"]!!).map { unify(it) }.toMutableList()
        if ("overstayed" !in ids) {
            val at = ids.indexOf("packages")
            ids.add(if (at >= 0) at + 1 else ids.size, "overstayed")
        }
        // Later desktop layers drop tracking/manifests for non-admin roles.
        if (roleKey != "admin") {
            ids.remove("manifests")
        }
        return ids.distinct().filter { it in SCREEN_IDS }
    }

    fun defaultActions(roleKey: String): List<String> =
        ROLE_ACTIONS[roleKey] ?: listOf("announce")

    fun defaultsFor(roleKey: String): PermissionGrant =
        PermissionGrant(defaultScreens(roleKey), defaultActions(roleKey))

    /**
     * Convert a stored staff_permissions.permissions JSON map into an allow
     * list. Modern rows carry screens[]; legacy denial-only rows carry
     * pages[]/actions[] denials and are inverted (desktop readPermissions).
     */
    fun fromStored(map: Map<String, Any?>?): PermissionGrant? {
        if (map == null) return null
        val screensRaw = map["screens"] as? List<*>
        if (screensRaw != null) {
            val screens = screensRaw.mapNotNull { (it as? String)?.takeIf { s -> s in SCREEN_IDS } }
            val actions = (map["actions"] as? List<*>)
                ?.mapNotNull { (it as? String)?.takeIf { a -> a in ACTION_IDS } }
                ?: emptyList()
            return PermissionGrant(screens.distinct(), actions.distinct())
        }
        val deniedPages = (map["pages"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
        val deniedActions = (map["actions"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
        val packageDenied = deniedPages.any {
            it in setOf("shipments", "my_packages", "sales_packages", "warehouse_packages", "packages")
        }
        val screens = SCREEN_IDS.filter { id ->
            if (id == "packages") !packageDenied else id !in deniedPages
        }
        val linkDenied = "link" in deniedActions
        val actions = ACTION_IDS.filter { id ->
            if (id in setOf("link_payment", "link_staff")) {
                id !in deniedActions && !linkDenied
            } else {
                id !in deniedActions
            }
        }
        return PermissionGrant(screens, actions)
    }

    /** Body written back on save: allow list plus legacy denial list. */
    fun toStored(grant: PermissionGrant): Map<String, Any?> {
        val deniedScreens = SCREEN_IDS.filter { it !in grant.screens }
        return mapOf(
            "screens" to grant.screens,
            "actions" to grant.actions,
            "pages" to deniedScreens
        )
    }
}

/** Desktop packageBelongsToEmployee: commission owner, else legacy owner fields. */
fun CargoPackage.belongsTo(employeeId: String?, name: String?, email: String?): Boolean {
    val ownerId = commission_employee_id?.takeIf { it.isNotBlank() }
    if (ownerId != null && !employeeId.isNullOrBlank()) {
        return ownerId == employeeId
    }
    val candidates = listOfNotNull(sales_rep, assigned_to, registered_by)
    if (candidates.isEmpty()) return false
    val nameLc = name?.lowercase()?.trim().orEmpty()
    val emailLc = email?.lowercase()?.trim().orEmpty()
    return candidates.any { raw ->
        val v = raw.lowercase().trim()
        (!employeeId.isNullOrBlank() && v == employeeId.lowercase()) ||
            (nameLc.isNotBlank() && v.contains(nameLc)) ||
            (emailLc.isNotBlank() && v.contains(emailLc)) ||
            (nameLc.isNotBlank() && nameLc.contains(v) && v.length >= 3)
    }
}
