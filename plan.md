## Story
Como usuario, quiero visualizar mis préstamos organizados en dos pestañas de vigentes e histórico, para distinguir fácilmente los préstamos pendientes de los ya saldados.

## Acceptance criteria
- [ ] **Given** que el usuario tiene préstamos vigentes y préstamos saldados, **when** abre la pantalla de Préstamos y alterna entre las pestañas "Deudas pendientes" e "Historial", **then** cada pestaña muestra únicamente los préstamos que le corresponden con su encabezado de sección ("Deudas pendientes" con contador de préstamos y "Historial de préstamos" con contador de registros), su mensaje de estado vacío dedicado, y el botón inferior "+ Registrar préstamo" visible únicamente en "Deudas pendientes" (mientras el botón `+` superior permanece disponible en ambas); además, al saldar un préstamo o al editar/eliminar un pago dejándolo nuevamente pendiente, el préstamo cambia automáticamente de pestaña.
- [ ] **Given** que el usuario está en la pantalla de Préstamos, **when** visualiza la pestaña "Deudas pendientes", **then** la tarjeta de resumen superior muestra el ícono de cartera morado con "Total por cobrar" y "Pagado" calculados únicamente sobre los préstamos vigentes; y **when** cambia a "Historial", **then** la tarjeta de resumen cambia al ícono de barras verde y muestra "Total prestado" y "Total pagado" de los préstamos en historial.
- [ ] **Given** que existen préstamos completados en la pestaña "Historial", **when** el usuario visualiza la lista, **then** cada préstamo se muestra en una tarjeta compacta fiel al diseño de referencia (avatar con iniciales, nombre, monto prestado y monto pagado, badge verde "Completado", fecha del último pago y menú de 3 puntos) con únicamente 2 opciones en su menú: "Reactivar deuda" (que mueve el préstamo de vuelta a "Deudas pendientes" sin alterar sus pagos ni ahorros para editarlo o gestionarlo desde vigentes) y "Ver historial de pagos" (que abre el detalle de abonos de ese préstamo).

## Plan
- Persistencia y dominio: extender directamente el modelo y la tabla existente de préstamos (sin crear nuevas entidades ni tablas) con el indicador de reactivación, agregar la operación de reactivar un préstamo saldado sin modificar pagos ni ahorros, el cálculo de totales separados para vigentes e historial y la obtención de la fecha de liquidación y ordenamiento cronológico del historial.
- Estado de presentación: añadir la pestaña activa al estado de Préstamos, particionar los préstamos en vigentes (pendientes o reactivados) e historial (completados no reactivados), exponer las métricas contextuales de cada pestaña y conectar la acción de reactivar deuda.
- Navegación por pestañas y resumen contextual: agregar el selector tipo píldora ("Deudas pendientes" / "Historial") con iconos y estado activo verde fiel al diseño, adaptar la tarjeta de resumen superior según la pestaña activa y ocultar el botón inferior "+ Registrar préstamo" en "Historial".
- Tarjeta compacta de historial e i18n: crear la tarjeta compacta de préstamo completado fiel al diseño con su menú de 3 puntos de 2 opciones ("Reactivar deuda" y "Ver historial de pagos"), su estado vacío dedicado y todas las etiquetas nuevas traducidas en los 4 idiomas soportados (`es`, `en`, `de`, `pt`).
- Verificación: agregar y ajustar pruebas de migración, dominio, estado de pantalla e interfaz para cubrir el cambio de pestañas, los totales por pestaña, el diseño compacto del historial, la reactivación sin alterar ahorros/pagos y la transición automática entre pestañas.

## Out of scope
- Filtros o buscador por persona, rango de fechas o categoría dentro de la pestaña "Historial".
- Botón de retroceso en el encabezado (la pantalla continúa integrada en la barra de navegación inferior con título "Préstamos" y botón `+` superior).
- Eliminar préstamos directamente desde la pestaña "Historial" (para editar o eliminar un préstamo completado primero se reactiva a "Deudas pendientes").
- Incluir préstamos en el respaldo/restauración de Google Drive.

## Suggestions (your call)
- Reutilizar la tarjeta de resumen actual parametrizando su ícono, colores y etiquetas (en lugar de duplicar el layout), ya que ambas pestañas comparten la misma estructura de dos métricas con separador vertical.
- Extraer la tarjeta compacta del historial como un componente dedicado reutilizando los helpers de avatar e iniciales ya compartidos entre las tarjetas vigentes y el detalle de pagos.

## Decisiones confirmadas
- **Resumen en "Deudas pendientes":** "Pagado" suma únicamente lo abonado en los préstamos vigentes (pendientes/reactivados), manteniendo coherencia estricta con los elementos visibles en esa pestaña.
- **Menú de 3 puntos en "Historial":** reemplaza la flecha `>` del mockup por el menú de 3 puntos con exactamente 2 opciones: **"Reactivar deuda"** y **"Ver historial de pagos"**.
- **Comportamiento de "Reactivar deuda":** devuelve el préstamo a "Deudas pendientes" sin borrar ni modificar pagos ni ahorros disponibles; al guardar una edición o cambio de pagos desde vigentes, si el saldo pendiente sigue en cero vuelve automáticamente a "Historial", y si queda saldo pendiente permanece en "Deudas pendientes" hasta volver a saldarse.
- **Botón inferior "+ Registrar préstamo":** visible solo en "Deudas pendientes" y oculto en "Historial" (el botón `+` superior se mantiene en ambas pestañas).
- **Modelo y persistencia simples:** extender directamente el modelo de dominio y la entidad existente de préstamos sin crear nuevas entidades ni tablas adicionales.
- **Fidelidad visual:** diseño basado en `design/historial_de_prestamos.png`.
