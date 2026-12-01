# Pruebas automáticas y registro de actividad

## Registro único: `docs/logs/registro_completo.txt`
Una línea por evento, campos separados por `|` (se abre en Excel: Datos → Desde texto → delimitador `|`):

`timestamp(UTC)|módulo|componente|evento|resultado|detalle`

| módulo | qué registra |
|---|---|
| `servidor` | cada petición HTTP como acción en español con el usuario (p. ej. `Se agregó la cita #5 de Corte con Luis para el 2026-12-01 a las 10:00 (usuario: cliente@correo.com)`); el código HTTP y los ms van en el detalle |
| `app` | `Inició sesión el usuario …`, `Cerró sesión el usuario …`, `Abrió la pantalla Citas (usuario: …)`, altas/cambios/bajas en la BD local (`Se agregó una especialidad (usuario: …)`, `Se actualizó un servicio …`, `Se eliminó una promoción …`) y pruebas de interfaz |
| `pruebas` / `app` / `servidor` | casos JUnit (PASS/FAIL/SKIP) y su resumen |

No se guardan contraseñas ni valores de la BD: solo qué ocurrió, sobre qué y quién lo hizo. Si no hay sesión (datos iniciales de la app) el usuario aparece como `sistema`.

## Demostración con el profesor
1. Encender el servidor (`./gradlew :server:run` o desde Android Studio). Crea/continúa el registro.
2. `python scripts/ejecutar_pruebas.py --reiniciar-registro` → pruebas JUnit (app + servidor) agregadas al registro.
3. Abrir la app en el emulador y correr `FlujoAdministradorTest` (clic derecho → Run). Inicia sesión como administrador, agrega una especialidad y **cierra la sesión al terminar**, pase o falle.
4. Hacer una acción a mano (por ejemplo, agregar un servicio) y abrir `registro_completo.txt`: aparece la acción.
5. Opcional: `python scripts/generar_reporte_parcial.py` → `docs/reporte_pruebas.pdf` y `docs/registro_logs.pdf`.

Si el servidor está apagado la app funciona igual, pero no se escribe el registro.
