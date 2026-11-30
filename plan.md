# Plan de Implementación: Búsqueda por persona en Préstamos Pendientes

## Objetivo
Agregar una funcionalidad de búsqueda por nombre de persona en la pestaña **Deudas pendientes** (`LoansTab.PENDING`) del módulo de préstamos:
1. Mostrar un botón **"Búsqueda por persona"** dentro de la tarjeta de resumen (`LoansSummaryCard` en variante `PENDING`).
2. Al presionar el botón, desplegar una caja de búsqueda por nombre **debajo de la card de resumen** (que muestra *Total por cobrar* y *Pagado*).
3. Filtrar en tiempo real las tarjetas de préstamos pendientes por nombre de persona (insensible a mayúsculas, tildes y espacios redundantes, reutilizando `matchesLoanPersonSearch`).
4. Recalcular dinámicamente los montos de la card de resumen (*Total por cobrar* y *Pagado*) y el contador de préstamos según los resultados filtrados.
5. Al volver a presionar el botón para ocultar la búsqueda, limpiar el texto buscado y restaurar todos los préstamos pendientes y totales completos.

---

## Flujo de interacción

```mermaid
flowchart TD
    A["Pestaña Deudas pendientes (estado inicial)"] --> B["LoansSummaryCard muestra Total por cobrar, Pagado y botón 'Búsqueda por persona'"]
    B -->|"Usuario toca 'Búsqueda por persona'"| C["Se despliega caja de búsqueda debajo de LoansSummaryCard"]
    C -->|"Usuario escribe nombre"| D["Filtra préstamos pendientes (case/accent-insensitive)"]
    D --> E["Recalcula Total por cobrar, Pagado y contador"]
    D -->|"Sin coincidencias"| F["Muestra tarjeta de estado vacío de búsqueda"]
    C -->|"Toca botón 'X' interno"| G["Limpia el texto y mantiene la caja abierta"]
    C -->|"Toca nuevamente 'Búsqueda por persona'"| H["Oculta la caja, limpia el filtro y restaura totales completos"]
```

---

## Cambios Propuestos

### 1. Capa de Dominio (`domain/usecase`)

#### `[MODIFY]` `app/src/main/java/com/example/money_saver_android/domain/usecase/LoanUseCase.kt`
Extender `filterActiveLoans` con un parámetro opcional `searchQuery: String = ""` (manteniendo compatibilidad con llamadas existentes de 1 argumento), replicando el patrón de `filterHistoryLoans`:

```kotlin
fun filterActiveLoans(loans: List<Loan>, searchQuery: String = ""): List<Loan> =
    loans.filter { !it.isInHistory && matchesLoanPersonSearch(it.personName, searchQuery) }
```

---

### 2. Capa de ViewModel (`viewmodel`)

#### `[MODIFY]` `app/src/main/java/com/example/money_saver_android/viewmodel/LoansViewModel.kt`
1. Extender `LoansUiState` manteniendo `activeLoans` intacto (lista completa de pendientes) y agregando estado de búsqueda dedicada para pendientes:
   - `val isPendingSearchVisible: Boolean = false`
   - `val pendingSearchQuery: String = ""`
   - `val filteredActiveLoans: List<Loan> = emptyList()`
2. En el `collect` del `init` de `LoansViewModel`:
   - Calcular `filteredActive = loanUseCase.filterActiveLoans(loanList, if (current.isPendingSearchVisible) current.pendingSearchQuery else "")`.
   - Actualizar `filteredActiveLoans = filteredActive`.
   - Calcular `totalReceivable = loanUseCase.calculateTotalReceivable(filteredActive)` y `totalPaid = loanUseCase.calculateTotalPaid(filteredActive)` para que pagos, ediciones, reactivaciones, eliminaciones o cambios de nombre de persona actualicen en vivo tanto la lista filtrada como los totales.
3. Agregar acciones públicas:
   - `togglePendingSearch()`: alterna `isPendingSearchVisible`. Al cerrar (`true -> false`), limpia `pendingSearchQuery = ""`, restaura `filteredActiveLoans = active` y recalcula `totalReceivable` y `totalPaid` globales.
   - `onPendingSearchQueryChange(query: String)`: actualiza `pendingSearchQuery`, asegura `isPendingSearchVisible = true`, recalcula `filteredActiveLoans`, `totalReceivable` y `totalPaid`.
   - `clearPendingSearch()`: delega a `onPendingSearchQueryChange("")` manteniendo abierta la caja de búsqueda.

---

### 3. Capa de UI (`ui` y `ui/components/loans`)

#### `[MODIFY]` `app/src/main/java/com/example/money_saver_android/ui/components/loans/LoansSummaryCard.kt`
Agregar parámetros opcionales que solo aplican cuando `onToggleSearchClick != null` (usado únicamente en `LoansSummaryVariant.PENDING`, dejando intactas las variantes `HISTORY` y `PERSONS`):
- `isSearchVisible: Boolean = false`
- `onToggleSearchClick: (() -> Unit)? = null`

Dentro del `Card`, envolver el contenido en un `Column`:
1. La fila existente con el ícono y las columnas de montos (*Total por cobrar* y *Pagado*).
2. Si `variant == LoansSummaryVariant.PENDING && onToggleSearchClick != null`:
   - Un separador sutil y un botón de ancho completo con bordes redondeados (`12.dp`), `testTag("btn_toggle_pending_loans_search")`, ícono `Icons.Default.Search` y texto `t("loans.actions.search_by_person")` (*"Búsqueda por persona"*).
   - En estado inactivo (`!isSearchVisible`): fondo `FieldBackground` con borde `BorderColor` y texto `TextPrimary`.
   - En estado activo (`isSearchVisible`): fondo `LoanPurpleAccent.copy(alpha = 0.16f)` con borde `LoanPurpleAccent.copy(alpha = 0.6f)`, texto en `LoanPurpleAccent` e ícono `Icons.Default.Close` al extremo derecho para indicar que puede cerrarse.

#### `[MODIFY]` `app/src/main/java/com/example/money_saver_android/ui/LoansView.kt`
1. Extraer un composable privado reutilizable `LoanPersonSearchField(...)` para compartir el diseño exacto del `OutlinedTextField` entre `HISTORY` y `PENDING` sin duplicación.
2. En el `when (state.selectedTab)` para `LoansTab.PENDING`:
   - Pasar a `LoansSummaryCard`:
     - `isSearchVisible = state.isPendingSearchVisible`
     - `onToggleSearchClick = { if (state.isPendingSearchVisible) hideKeyboard(...); loansViewModel.togglePendingSearch() }`
3. **Inmediatamente debajo** del bloque `when (state.selectedTab)` de `LoansSummaryCard`:
   - Si `state.selectedTab == LoansTab.PENDING && state.isPendingSearchVisible`:
     - Renderizar `LoanPersonSearchField` con:
       - `value = state.pendingSearchQuery`
       - `onValueChange = loansViewModel::onPendingSearchQueryChange`
       - `onClearClick = loansViewModel::clearPendingSearch`
       - `placeholder = t("loans.pending.search_placeholder")`
       - `inputTestTag = "input_loans_pending_search"`
       - `clearButtonTestTag = "btn_clear_loans_pending_search"`
4. En el encabezado de sección de `LoansTab.PENDING`:
   - Mostrar el conteo usando `state.filteredActiveLoans.size` (en lugar de `state.activeLoans.size`).
5. En el listado de `LoansTab.PENDING`:
   - Si `state.activeLoans.isEmpty()`: mantener el estado vacío actual (`text_loans_empty`).
   - Else if `state.filteredActiveLoans.isEmpty()`: mostrar `LoansEmptyCard` con `t("loans.empty.pending_search_message")` y `testTag = "text_loans_pending_search_empty"`.
   - Else: renderizar `state.filteredActiveLoans`.

---

### 4. Internacionalización (`app/src/main/assets`)

#### `[MODIFY]` `app/src/main/assets/es.json`, `en.json`, `de.json`, `pt.json`

Agregar las nuevas claves en los 4 idiomas:

| Clave | `es` | `en` | `de` | `pt` |
|---|---|---|---|---|
| `loans.actions.search_by_person` | `"Búsqueda por persona"` | `"Search by person"` | `"Suche nach Person"` | `"Busca por pessoa"` |
| `loans.pending.search_placeholder` | `"Buscar por nombre de persona"` | `"Search by person name"` | `"Nach Personennamen suchen"` | `"Buscar por nome da pessoa"` |
| `loans.empty.pending_search_message` | `"No se encontraron préstamos pendientes para esa búsqueda"` | `"No pending loans found for that search"` | `"Keine offenen Kredite für diese Suche gefunden"` | `"Nenhum empréstimo pendente encontrado para essa busca"` |

---

### 5. Pruebas (`app/src/test`)

#### `[MODIFY]` `app/src/test/java/com/example/money_saver_android/domain/LoanUseCaseTest.kt`
- Agregar prueba unitaria para `filterActiveLoans(loans, searchQuery)` verificando coincidencia insensible a mayúsculas, tildes, espacios y exclusión de préstamos ya en historial.

#### `[MODIFY]` `app/src/test/java/com/example/money_saver_android/viewmodel/LoansViewModelTest.kt`
- Agregar pruebas para `togglePendingSearch`, `onPendingSearchQueryChange`, `clearPendingSearch`, recálculo de `totalReceivable`/`totalPaid`, actualización reactiva tras registrar un pago con filtro activo, y restauración completa al cerrar la búsqueda.

#### `[MODIFY]` `app/src/test/java/com/example/money_saver_android/ui/LoansViewTest.kt`
- Agregar prueba de UI en Compose/Robolectric que valide:
  - El botón *"Búsqueda por persona"* (`btn_toggle_pending_loans_search`) es visible dentro de la card en `PENDING` y no existe en `HISTORY` ni `PERSONS`.
  - Inicialmente `input_loans_pending_search` no existe.
  - Al tocar `btn_toggle_pending_loans_search`, `input_loans_pending_search` aparece **debajo** de `card_loans_summary` (validando coordenadas verticales con `getUnclippedBoundsInRoot()`).
  - Escribir un nombre (sin tildes/minúsculas) filtra las cards, actualiza `text_loans_count`, `text_loans_total_receivable` y `text_loans_total_paid`.
  - Una búsqueda sin resultados muestra `text_loans_pending_search_empty` y `"0 préstamos"`.
  - Tocar `btn_clear_loans_pending_search` limpia el texto y restaura todos los pendientes manteniendo la caja visible.
  - Tocar nuevamente `btn_toggle_pending_loans_search` oculta la caja, limpia el filtro y restaura los totales completos.

#### `[MODIFY]` `app/src/test/java/com/example/money_saver_android/i18n/I18nManagerTest.kt`
- Agregar las 3 nuevas claves a `requiredKeys` para validar su presencia en `es`, `en`, `de` y `pt`.

---

## Plan de Verificación

### Pruebas Automatizadas
```bash
./gradlew testDebugUnitTest \
  --tests "com.example.money_saver_android.domain.LoanUseCaseTest" \
  --tests "com.example.money_saver_android.viewmodel.LoansViewModelTest" \
  --tests "com.example.money_saver_android.ui.LoansViewTest" \
  --tests "com.example.money_saver_android.i18n.I18nManagerTest" \
  --tests "com.example.money_saver_android.adversarial.LoansHistoryTabsAdversarialTest"
```

### Verificación Manual
1. Abrir la app e ir a la pestaña **Préstamos → Deudas pendientes**.
2. Verificar que dentro de la card de resumen (*Total por cobrar* / *Pagado*) aparece el botón **Búsqueda por persona** y que la caja de texto está oculta inicialmente.
3. Tocar **Búsqueda por persona** y confirmar que la caja de texto se despliega **debajo de la card**.
4. Escribir el nombre parcial de una persona (probando mayúsculas/minúsculas y sin tildes) y verificar que se filtran las tarjetas y que *Total por cobrar*, *Pagado* y el contador reflejan solo esa persona.
5. Probar el botón `X` dentro de la caja (limpia el texto) y volver a tocar **Búsqueda por persona** (oculta la caja y restaura los montos y listado completos).
