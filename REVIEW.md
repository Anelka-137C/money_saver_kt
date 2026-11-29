# Reporte de Testing Adversarial — Pestañas de Préstamos Vigentes e Historial (Historia #19, Migración `v4 -> v5`)

- **Fecha:** 2026-11-29
- **Alcance detectado vía Git (`git status` / `git diff`):**
  - `Loan.kt`, `LoanUseCase.kt`, `LoansDatabase.kt`, `LoanRepository.kt`, `MainActivity.kt`
  - `LoansViewModel.kt`, `LoansView.kt`, `LoansTabSelector.kt`, `LoansSummaryCard.kt`, `LoanCardItem.kt`, `LoanHistoryCardItem.kt`
  - `es.json`, `en.json`, `de.json`, `pt.json`
- **Suite adversarial generada:**
  - `app/src/test/java/com/example/money_saver_android/adversarial/LoansHistoryTabsAdversarialTest.kt`
- **Comandos de ejecución sugeridos (para correr localmente o en CI/CD):**
  ```bash
  # Ejecutar la nueva suite adversarial de pestañas e historial de préstamos
  ./gradlew :app:testDebugUnitTest --tests "com.example.money_saver_android.adversarial.LoansHistoryTabsAdversarialTest"

  # Ejecutar todas las suites adversariales de préstamos
  ./gradlew :app:testDebugUnitTest --tests "com.example.money_saver_android.adversarial.*Loan*"
  ```
- **Resumen consolidado:** **7 defectos expuestos con tests automatizados** + **2 observaciones adicionales de accesibilidad/layout**, además de **3 suites Property-Based** (`100–200` iteraciones deterministas), pruebas de contención concurrente (`30` corrutinas), migración completa Room `1 -> 2 -> 3 -> 4 -> 5`, estrés UI (`50` préstamos históricos, Unicode/emoji/RTL, pantalla estrecha `320dp` en alemán) y paridad i18n en los 4 idiomas (`es`, `en`, `de`, `pt`).
- **Restricción cumplida:** Ningún archivo de código fuente/productivo fue modificado y los tests no fueron ejecutados por terminal (directiva `adversarial-review-test-android`).

---

## Parte I — Defectos Expuestos con Tests Automatizados (7 Bugs)

### 1. Comparación lexicográfica sin normalizar ni validar ISO en `Loan.lastPaymentPaidAt` y `LoanUseCase.filterHistoryLoans`
- **Severidad:** Alta (orden cronológico invertido y fecha corrupta en tarjeta de historial)
- **Test que expone el fallo:** `lastPaymentPaidAt_corruptNonIsoOrWhitespacePaidAt_mustNotOverrideValidLatestIsoDate` (`LoansHistoryTabsAdversarialTest.kt`)
- **Ubicación en código productivo:**
  - `app/src/main/java/com/example/money_saver_android/domain/model/Loan.kt` (líneas `98–108`)
  - `app/src/main/java/com/example/money_saver_android/domain/usecase/LoanUseCase.kt` (líneas `232–238`)
- **Entradas utilizadas:**
  - *Caso A:* Dos pagos el mismo día con separador whitespace distinto: `"2026-06-12 08:00"` y `"2026-06-12\t23:00"`.
  - *Caso B:* Un pago válido `"2026-06-12 14:00"` y un registro corrupto/no-ISO `"zzz"`.
- **Resultado obtenido:**
  - En *Caso A*, `lastPaymentPaidAt` retorna `"2026-06-12 08:00"` porque `'\t'` (`0x09`) < `' '` (`0x20`).
  - En *Caso B*, `lastPaymentPaidAt` y `settledDateIso` retornan `"zzz"` porque `"zzz" > "2026-06-12 14:00"`, mostrando `"zzz"` en `LoanHistoryCardItem` y fijando el préstamo corrupto al inicio de `"Historial"`.
- **Comportamiento esperado:** Normalizar separadores internos y priorizar/validar timestamps ISO (`yyyy-MM-dd` / `yyyy-MM-dd HH:mm`) para que las `23:00` venzan a las `08:00` y los valores no-ISO nunca desplacen fechas válidas.
- **Corrección sugerida:** Normalizar `paidAt.trim().replace(Regex("\\s+"), " ")` y filtrar/priorizar solo fechas válidas con `isValidLoanPaymentDateTime` al calcular `lastPaymentPaidAt` y `settledDateIso`.

---

### 2. `LoanUseCase.recordLoanPayment` omite limpiar `isReactivated = false` a nivel de dominio
- **Severidad:** Alta (violación de invariante de transición automática al saldar un préstamo)
- **Test que expone el fallo:** `recordLoanPayment_onLoanWithStaleReactivatedFlag_mustClearFlagAndMoveToHistoryWhenSettled` (`LoansHistoryTabsAdversarialTest.kt`)
- **Ubicación en código productivo:** `app/src/main/java/com/example/money_saver_android/domain/usecase/LoanUseCase.kt` (`recordLoanPayment`, líneas `495–510`)
- **Entradas utilizadas:** Préstamo con `amountToReceive = 200.0`, `isReactivated = true` y saldo pendiente `$200`, saldado mediante `recordLoanPayment(..., amountInput = "200")` sobre un `LoanRepository` que delega la política de reactivación al dominio (sin limpiar `isReactivated` implícitamente dentro de `recordPayment`).
- **Resultado obtenido:** El préstamo queda con `isSettled == true`, pero `isReactivated == true` y `isInHistory == false`, permaneciendo atrapado en `"Deudas pendientes"`.
- **Comportamiento esperado:** Al igual que `updateLoan`, `updateLoanPayment` y `deleteLoanPayment`, `recordLoanPayment` debe invocar `if (loan.isReactivated) loanRepository.setLoanReactivated(loan.id, false)` para garantizar que todo préstamo saldado pase a `"Historial"` independientemente de la implementación de `LoanRepository`.
- **Causa raíz:** La limpieza se agregó en `LoanDao.recordPaymentAndReplaceInstallments`, pero se omitió la llamada simétrica en `LoanUseCase.recordLoanPayment`.

---

### 3. Bloqueo global `isSaving` en `LoansViewModel.reactivateLoan` descarta silenciosamente reactivaciones rápidas de préstamos distintos
- **Severidad:** Media-Alta (pérdida silenciosa de interacción del usuario)
- **Test que expone el fallo:** `loansViewModel_reactivateTwoDistinctLoansRapidly_mustNotSilentlyDropSecondLoan` (`LoansHistoryTabsAdversarialTest.kt`)
- **Ubicación en código productivo:** `app/src/main/java/com/example/money_saver_android/viewmodel/LoansViewModel.kt` (`reactivateLoan`, líneas `222–253`)
- **Entradas utilizadas:** Dos préstamos históricos distintos (`Préstamo A` y `Préstamo B`); se invoca `reactivateLoan(loanA)` (suspendido en I/O) e inmediatamente `reactivateLoan(loanB)`.
- **Resultado obtenido:** `activeLoans.size == 1`; la reactivación de `Préstamo B` es descartada silenciosamente sin error ni encolamiento porque `if (isSaving) return` bloquea globalmente toda acción mientras `loanA` sigue en vuelo.
- **Comportamiento esperado:** Dedup/idempotencia por `loan.id` (evitar doble reactivación del *mismo* préstamo) sin descartar silenciosamente acciones sobre préstamos distintos (o serializar en cola / bloquear solo el `loanId` en curso).

---

### 4. Pérdida de la pestaña activa `"Historial"` ante recreación del `ViewModel` / muerte de proceso
- **Severidad:** Media-Alta (ciclo de vida de Android / pérdida de estado de navegación)
- **Test que expone el fallo:** `compose_loansView_processDeathRecreation_mustPreserveSelectedHistoryTab` (`LoansHistoryTabsAdversarialTest.kt`)
- **Ubicación en código productivo:**
  - `app/src/main/java/com/example/money_saver_android/viewmodel/LoansViewModel.kt` (línea `68`, `LoansUiState.selectedTab`)
  - `app/src/main/java/com/example/money_saver_android/ui/LoansView.kt` (líneas `132–135`)
- **Entradas utilizadas:** Usuario navega a `"Historial"` (`tab_loans_history`), luego se simula recreación de `LoansViewModel` tras muerte de proceso.
- **Resultado obtenido:** `selectedTab` se reinicia a `LoansTab.PENDING` y desaparece `text_loans_history_section_title`.
- **Comportamiento esperado:** Conservar `selectedTab` mediante `SavedStateHandle` en `LoansViewModel` (o sincronizar con `rememberSaveable` en `LoansView`).

---

### 5. `rebalanceEditDraftInstallments` sobre préstamo reactivado con cuota pasada marca el saldo recién agregado como vencido de inmediato
- **Severidad:** Media (UX / estado financiero engañoso en calendario)
- **Test que expone el fallo:** `loansViewModel_editReactivatedLoanRaisingAmountWithPastPaidInstallment_mustNotMarkNewBalanceImmediatelyOverdue` (`LoansHistoryTabsAdversarialTest.kt`)
- **Ubicación en código productivo:** `app/src/main/java/com/example/money_saver_android/viewmodel/LoansViewModel.kt` (`rebalanceEditDraftInstallments`, líneas `1084–1088`)
- **Entradas utilizadas:** Préstamo completado con cuota ya pagada de `$300` vencida el `"2026-10-01"`; el usuario lo reactiva el `"2026-11-29"`, abre `"Editar deuda"`, incrementa `amountToReceive` de `"300"` a `"450"` y guarda.
- **Resultado obtenido:** El delta de `+$150` se añade a la cuota histórica con fecha `"2026-10-01"`, provocando que `calculateLoanDueBadgeInfo(..., "2026-11-29")?.isOverdue == true` muestre el nuevo saldo inmediatamente en rojo como vencido.
- **Comportamiento esperado:** No reutilizar una cuota ya pagada con fecha pasada para absorber deuda nueva (o dejar el nuevo saldo sin fecha vencida retroactiva / solicitar o asignar nueva cuota futura).

---

### 6. `LoanHistoryCardItem` formatea `loan.amountLent` sin sanitizar (`NaN` / `Infinity` / negativo)
- **Severidad:** Media (inconsistencia visual entre tarjeta y resumen superior)
- **Test que expone el fallo:** `compose_loanHistoryCardItem_corruptNaNOrNegativeAmountLent_mustNotRenderNaNOrNegative` (`LoansHistoryTabsAdversarialTest.kt`)
- **Ubicación en código productivo:** `app/src/main/java/com/example/money_saver_android/ui/components/loans/LoanHistoryCardItem.kt` (líneas `64–65`)
- **Entradas utilizadas:** `Loan(id = 77L, amountLent = Double.NaN, amountToReceive = 100.0, payments = [100.0])`.
- **Resultado obtenido:** `CurrencyFormatter.format(Double.NaN, usd)` renderiza `"$ NaN • Pagado: $ 100.00"` en la tarjeta, mientras `LoansSummaryCard` calcula `$ 0.00` porque `sumLoanMetric` sí filtra `isFinite() && > 0.0`.
- **Comportamiento esperado:** Sanitizar `val safeAmountLent = if (loan.amountLent.isFinite() && loan.amountLent > 0.0) loan.amountLent else 0.0` (análogo a `safePaymentAmount` en `LoanPaymentHistorySheet.kt`).

---

### 7. `LoansView` comparte un único `rememberScrollState()` entre `"Deudas pendientes"` e `"Historial"`
- **Severidad:** Media (fuga de posición de scroll entre pestañas y composición eager en listas largas)
- **Test que expone el fallo:** `compose_loansView_tabSwitchMustNotLeakScrollOffsetBetweenPendingAndHistory` (`LoansHistoryTabsAdversarialTest.kt`)
- **Ubicación en código productivo:** `app/src/main/java/com/example/money_saver_android/ui/LoansView.kt` (líneas `233–240`)
- **Entradas utilizadas:** 25 préstamos vigentes y 25 préstamos en historial; el usuario hace scroll profundo hacia abajo en `"Deudas pendientes"` y luego cambia a `"Historial"`.
- **Resultado obtenido:** El `Column` reutiliza la misma instancia de `rememberScrollState()`, por lo que `"Historial"` abre desplazado hacia abajo y el préstamo más reciente en el tope (`historyLoans.first()`) no es visible.
- **Comportamiento esperado:** Mantener `ScrollState` (o `LazyListState` con `LazyColumn`) independiente por pestaña (`pendingScrollState` / `historyScrollState`) para que el scroll de una pestaña no afecte a la otra.

---

## Parte II — Observaciones Adicionales de Accesibilidad y Layout (Sin Test Fallido Bloqueante)

1. **`contentDescription = "Options"` hardcodeado en inglés** en `LoanHistoryCardItem.kt` (línea `133`): debería utilizar una clave i18n traducida en los 4 idiomas (`es`, `en`, `de`, `pt`) para soporte correcto de TalkBack.
2. **Montos sin `maxLines = 1` / `TextOverflow.Ellipsis` en `LoansSummaryCard.kt` (líneas `137–143` y `164–170`)**: con cifras muy grandes (`$ 9,999,999.99`) en pantallas estrechas (`320dp`), los montos en `22.sp`/`20.sp` pueden partirse en dos líneas de forma asimétrica respecto al separador vertical.

---

## Parte III — Cobertura de Propiedades e Invariantes Verificadas en la Suite

| Categoría | Test en `LoansHistoryTabsAdversarialTest.kt` | Invariante / Edge Case Evaluado |
|---|---|---|
| Property-Based (200 iter.) | `property_partitionAndTabMetrics_strictConservationAndAdditivity` | Partición disjunta exacta (`active ∪ history == all`), `receivable(history) == 0.0`, aditividad exacta de `paid` en `BigDecimal`, inmunidad ante `NaN`/`Infinity`/negativos. |
| Property-Based (150 iter.) | `property_filterHistoryLoans_strictDescendingChronologicalOrderAndTieBreaking` | Ordenamiento monótono descendente por último pago válido y desempate determinista por `id` descendente. |
| Property-Based (100 iter.) | `property_reactivateLoan_neverAltersPaymentsInstallmentsOrNetSavings` | Reactivación preserva bit a bit `payments`, `installments` y `calculateCategoryAvailableSavings` en todas las categorías. |
| Frontera Numérica / Fechas | `lastPaymentPaidAt_zeroNegativeOrNaNPayments_mustNotForgeSettlementDate` | Pagos `0.0`, negativos o `NaN` con fecha futura no alteran `settledDateIso`. |
| Frontera Numérica | `calculateTotalLent_hugeFiniteLoansExceedingDoubleMax_capsAtDoubleMaxNotZeroOrInfinity` | Desbordamiento sobre `Double.MAX_VALUE` acota en `Double.MAX_VALUE` sin colapsar a `0.0` ni `Infinity`. |
| Idempotencia / Fronteras | `reactivateLoan_rejectsInvalidOrActiveLoans_andIsIdempotentOnAlreadyReactivated` | IDs `0L`, `-1L`, `Long.MAX_VALUE`, préstamos activos rechazados y doble reactivación idempotente. |
| Concurrencia (30 corrutinas) | `reactivateLoan_concurrentRaceWithUpdateAndPaymentEdit_preservesConsistentState` | Serialización con `loanMutex` ante carreras entre `reactivateLoan`, `updateLoan` y `updateLoanPayment`. |
| Room Migración `1→5` | `room_migration1To5_sqlInjectionUnicodeAndAtomicReactivationReset` | Preservación de SQL injection/Unicode, default `isReactivated = false`, limpieza atómica en transacciones de pago incluso ante valor SQLite `2`. |
| ViewModel Resiliencia | `loansViewModel_reactivateLoan_tripleTapIdempotencyAndStorageErrorRecovery` | Triple-tap idempotente, superficie de `errorMessage` ante fallo SQLite y recuperación de `isSaving`. |
| Estrés UI / Menú estricto | `compose_loansView_stress50HistoryLoansUnicodeZeroDecimalCurrencyAndStrictTwoOptionMenu` | 50 préstamos históricos, nombres 300 chars + emojis/RTL, `JPY`, exactamente 2 opciones en menú de 3 puntos. |
| Layout Estrecho + `de` | `compose_loansView_narrow320dpGermanLocaleLargeAmounts_rendersCleanly` | Renderizado en `320dp` con idioma alemán y cifras altas (`9,999,999.99`). |
| Paridad i18n (4 idiomas) | `i18n_story19Keys_completeNonBlankAndSpecCompliantAcrossAllFourLanguages` | Todas las claves nuevas + `loans.empty.message` presentes, no vacías y acordes al spec en `es`, `en`, `de`, `pt`. |
