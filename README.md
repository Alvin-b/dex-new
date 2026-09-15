# DEX Logistics — Android Logistics & Freight Workspace

DEX Logistics is a production-grade Android application for China-to-Kenya air and sea cargo operations. It provides live package tracking, consignment management, manifest ingestion, payment proof workflows, staff management, commission ledger, and KRA eTIMS financial compliance.

---

## Architecture Overview

The app follows a modern Clean MVVM architecture with Kotlin, Jetpack Compose (Material 3), Room, Retrofit, and DataStore:

```text
com.example/
├── MainActivity.kt               # Entry point, session lifecycle & edge-to-edge container
├── domain/                       # Core domain entities & business rules
│   ├── Models.kt                 # CargoPackage, PaymentNotification, ManifestRow, RevenueSummary, etc.
│   └── UserRole.kt               # Role-based access definitions & commission rate rules
├── data/                         # Data layer & API integrations
│   ├── SupabaseApi.kt            # Supabase Auth, REST (cargo_packages, commissions), & Storage
│   ├── BackendApi.kt             # Backend automation API (tracking, XLSX manifest parser, eTIMS)
│   ├── DexRepository.kt          # Single repository coordinating Supabase & Room offline cache
│   ├── SessionManager.kt         # DataStore preferences session persistence
│   └── RoomCache.kt              # Offline SQLite cache (AppDatabase, CachedCargoPackage, DAO)
├── ui/                           # Jetpack Compose screens
│   ├── LoginScreen.kt            # Authentication screen with role shortcuts & branding
│   ├── DashboardScreen.kt        # Role-scoped bottom navigation & operational KPI overview
│   ├── PackagesScreen.kt         # Searchable packages list, category filter chips, EN/CN pickup reminder
│   ├── TrackingScreen.kt         # Multi-carrier tracking pipeline with 17TRACK & ParcelsApp links
│   ├── ManifestScreen.kt         # Excel .xlsx manifest ingestion, preview & commit
│   ├── PaymentEvidenceScreen.kt  # Photo picker, Supabase Storage uploads & package linking
│   ├── FinanceScreen.kt          # Receivables, eTIMS KRA submission & margin calculator
│   ├── StaffScreen.kt            # Team management & role provisioning
│   ├── CommissionsScreen.kt      # Role-based commission calculations & accruals
│   └── theme/                    # DEX brand dark theme, colors & typography
```

---

## Role-Based Access Control Matrix

| Feature / Screen | Administrator | Sales Manager | Sales Rep | Logistics Manager | Finance Manager |
|---|:---:|:---:|:---:|:---:|:---:|
| **Operations Overview** | Full Access | Full Access | Full Access | Full Access | Full Access |
| **Cargo Packages** | All Packages | All Packages | Assigned Only | All Packages | View Invoices |
| **Manifest Ingestion** | Yes | Yes | No | No | No |
| **Payment Evidence** | Upload & Link | View | View | Upload & Link | View |
| **Package Tracking** | Yes | Yes | Yes | Yes | Excluded |
| **Finance & eTIMS** | Full Access | No | No | No | Full Access |
| **Staff Provisioning** | Yes | No | No | No | No |
| **Commissions** | Ledger (0%) | 2% Rate | 5% Rate | 1.5% Rate | Excluded (0%) |

---

## Core Business Rules

1. **Supabase as Source of Truth**: Shared business data resides in Supabase PostgreSQL (`cargo_packages`, `user_roles`, `payment_notifications`, `commissions`).
2. **Room Offline Cache**: Room is used strictly as an offline fallback when network is unavailable. When online, fresh Supabase data overwrites stale cached records.
3. **Status Immutability**: Cleared, collected, or released packages cannot be reduced or reverted to earlier statuses (`registered`, `pending`, `unpaid`).
4. **Zero-Permission Photo Picker**: Uses Android system photo picker (`ActivityResultContracts.PickVisualMedia`) without broad storage permissions.
5. **Client Pickup Reminders**: Provides English and Chinese pickup notification templates with instant one-tap copy to clipboard.

---

## Building and Running

### Prerequisites
- JDK 17+
- Android SDK Platform 36

### Configuration
Copy `local.properties.example` or configure `.env`:
```properties
SUPABASE_URL=https://bxbpuqzrbvkfrmwohqwd.supabase.co
SUPABASE_ANON_KEY=your_publishable_anon_key
BACKEND_BASE_URL=https://project--5e9b81ad-6c63-4331-af7a-01008019e17f.lovable.app
```

### Build Debug APK
```bash
gradle assembleDebug
```
Or using the Gradle wrapper:
```bash
./gradlew assembleDebug
```

The compiled APK will be generated at:
`app/build/outputs/apk/debug/app-debug.apk`

---

## Testing
Run local Robolectric unit and UI tests:
```bash
gradle :app:testDebugUnitTest
```
