#!/usr/bin/env python3
"""Genera los PDF de la entrega a partir de docs/logs/ejecucion_pruebas.log.

Uso:
    pip install reportlab
    python scripts/ejecutar_pruebas.py          # primero genera el log
    python scripts/generar_reporte_parcial.py   # despues genera los PDF

Salidas:
    docs/reporte_pruebas.pdf   Reporte (portada + 3 paginas) con resumen, SLI/SLO, etc.
    docs/registro_logs.pdf     Solo los logs de cada prueba automatizada, sin nada mas.
Todos los numeros del reporte (casos, PASS/FAIL, tiempos, SLIs, fecha) se calculan del log.
"""
import os
import sys
from collections import OrderedDict
from datetime import datetime, timezone

from reportlab.lib import colors
from reportlab.lib.pagesizes import A4, landscape
from reportlab.lib.styles import ParagraphStyle, getSampleStyleSheet
from reportlab.lib.units import cm
from reportlab.pdfbase.pdfmetrics import stringWidth
from reportlab.platypus import (PageBreak, Paragraph, SimpleDocTemplate, Spacer,
                                Table, TableStyle)

RAIZ = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
LOG = os.path.join(RAIZ, "docs", "logs", "ejecucion_pruebas.log")
SALIDA_REPORTE = os.path.join(RAIZ, "docs", "reporte_pruebas.pdf")
SALIDA_LOGS = os.path.join(RAIZ, "docs", "registro_logs.pdf")
REGISTRO = os.path.join(RAIZ, "docs", "logs", "registro_completo.txt")

MODALIDAD = "Revisión presencial en horarios de 15 min: viernes 20–21 h y sábado 09–12 h"

# Descripcion de cada suite (modulo, suite) -> que verifica
SUITES = OrderedDict([
    (("app", "BarberRepositoryTest"), "Alta/edición de barberos y filtro de activos"),
    (("app", "CatalogTest"), "Precios, formato y categorías del catálogo"),
    (("app", "ExampleUnitTest"), "Comprobación básica del entorno de pruebas"),
    (("app", "ReminderAndRecoveryPolicyTest"), "Recordatorios 24 h/1 h y recuperación"),
    (("app", "SchedulingTest"), "Horarios, turnos, bloqueos y política de 2 h"),
    (("app", "ServiceRepositoryTest"), "Alta/edición y baja lógica de servicios"),
    (("app", "ActivityLoggerTest"), "Registro de actividad: resume escrituras de la BD local"),
    (("servidor", "AvailabilityTest"), "Disponibilidad, bloqueos y slots ocupados"),
    (("servidor", "SecurityTest"), "Hash compatible con la app, tokens y expiración"),
    (("servidor", "ActivityLogTest"), "Registro de actividad: formato de línea y escritura"),
])

AZUL = colors.HexColor("#1F3A5F")
AZUL_CLARO = colors.HexColor("#E8EEF6")
GRIS = colors.HexColor("#F5F7FA")
GRIS_TXT = colors.HexColor("#667085")
BORDE = colors.HexColor("#D0D5DD")
VERDE = colors.HexColor("#1B7F3B")
ROJO = colors.HexColor("#B42318")
NARANJA = colors.HexColor("#B54708")


def esc(t):
    return t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")


def leer_lineas_log():
    if not os.path.exists(LOG):
        sys.exit(f"No existe {LOG}. Ejecuta primero: python scripts/ejecutar_pruebas.py")
    with open(LOG, encoding="utf-8") as f:
        lineas = [l.rstrip("\n") for l in f if l.strip()]
    if not lineas:
        sys.exit("El log está vacío.")
    return lineas


def leer_casos(lineas):
    casos = []
    for linea in lineas:
        partes = linea.split("|")
        if len(partes) == 6 and partes[4] in ("PASS", "FAIL", "SKIP"):
            ts, mod, suite, caso, res, ms = partes
            casos.append(dict(ts=ts, mod=mod, suite=suite, caso=caso, res=res, ms=float(ms)))
    if not casos:
        sys.exit("El log no contiene casos de prueba.")
    return casos


def fmt_s(x):
    return f"{x:.3f}".replace(".", ",")


def parse_ts(ts):
    dt = datetime.fromisoformat(ts.replace("Z", "+00:00"))
    return dt if dt.tzinfo else dt.replace(tzinfo=timezone.utc)


# ======================================================================
#  REPORTE (portada + 3 paginas)
# ======================================================================
def portada_y_pie(canvas, doc):
    """Dibuja la portada (pagina 1) o el encabezado/pie (resto)."""
    w, h = A4
    canvas.saveState()
    if doc.page == 1:
        canvas.setFillColor(AZUL)
        canvas.rect(0, h - 9.5 * cm, w, 9.5 * cm, stroke=0, fill=1)
        canvas.setFillColor(colors.HexColor("#F2B84B"))
        canvas.rect(0, h - 9.5 * cm, w, 0.25 * cm, stroke=0, fill=1)
        canvas.setFillColor(colors.white)
        canvas.setFont("Helvetica-Bold", 38)
        canvas.drawString(2 * cm, h - 4.6 * cm, "BarberManager")
        canvas.setFont("Helvetica", 17)
        canvas.drawString(2 * cm, h - 6.0 * cm, "Reporte de pruebas automáticas")
        canvas.setFont("Helvetica", 12)
        canvas.setFillColor(colors.HexColor("#C9D6E8"))
        canvas.drawString(2 * cm, h - 7.0 * cm, "3er parcial — Evaluación de la implementación")
    else:
        canvas.setFillColor(AZUL)
        canvas.rect(0, h - 1.1 * cm, w, 1.1 * cm, stroke=0, fill=1)
        canvas.setFillColor(colors.white)
        canvas.setFont("Helvetica-Bold", 9)
        canvas.drawString(2 * cm, h - 0.72 * cm, "BarberManager")
        canvas.setFont("Helvetica", 9)
        canvas.drawRightString(w - 2 * cm, h - 0.72 * cm,
                               "Reporte de pruebas automáticas · 3er parcial")
        canvas.setStrokeColor(BORDE)
        canvas.line(2 * cm, 1.5 * cm, w - 2 * cm, 1.5 * cm)
        canvas.setFillColor(GRIS_TXT)
        canvas.setFont("Helvetica", 8)
        canvas.drawString(2 * cm, 1.0 * cm, "Generado a partir de docs/logs/ejecucion_pruebas.log")
        canvas.drawRightString(w - 2 * cm, 1.0 * cm, f"Página {doc.page} de 4")
    canvas.restoreState()


def generar_reporte(casos):
    ahora = datetime.now(timezone.utc)
    total = len(casos)
    n_pass = sum(c["res"] == "PASS" for c in casos)
    n_fail = sum(c["res"] == "FAIL" for c in casos)
    n_skip = sum(c["res"] == "SKIP" for c in casos)
    seg_total = sum(c["ms"] for c in casos) / 1000
    por_suite = OrderedDict()
    for c in casos:
        por_suite.setdefault((c["mod"], c["suite"]), []).append(c)
    n_suites = len(por_suite)
    previstas = len(SUITES)
    ejecutadas_previstas = len([k for k in SUITES if k in por_suite])
    por_mod = {m: [c for c in casos if c["mod"] == m] for m in ("app", "servidor")}
    ultimo = max(parse_ts(c["ts"]) for c in casos)
    fecha = ultimo.astimezone().strftime("%d/%m/%Y")
    edad_h = (ahora - ultimo).total_seconds() / 3600

    ss = getSampleStyleSheet()
    normal = ParagraphStyle("n", parent=ss["Normal"], fontSize=10, leading=14.5,
                            textColor=colors.HexColor("#1D2939"))
    celda = ParagraphStyle("c", parent=normal, fontSize=8.5, leading=11)
    celda_b = ParagraphStyle("cb", parent=celda, fontName="Helvetica-Bold",
                             textColor=colors.white)
    celda_c = ParagraphStyle("cc", parent=celda, alignment=1)
    celda_cb = ParagraphStyle("ccb", parent=celda_b, alignment=1)
    h1 = ParagraphStyle("h1", parent=ss["Heading1"], textColor=AZUL, fontSize=14,
                        leading=17, spaceBefore=0, spaceAfter=0)
    sub = ParagraphStyle("s", parent=normal, fontSize=13, alignment=1, textColor=colors.grey)
    nota = ParagraphStyle("nota", parent=normal, fontSize=8, leading=11, textColor=GRIS_TXT)
    codigo = ParagraphStyle("cod", parent=normal, fontName="Courier", fontSize=8.5,
                            leading=12, textColor=colors.HexColor("#1D2939"))
    kpi_num = ParagraphStyle("kn", parent=normal, fontName="Helvetica-Bold", fontSize=22,
                             leading=26, alignment=1)
    kpi_txt = ParagraphStyle("kt", parent=normal, fontSize=8, leading=10, alignment=1,
                             textColor=GRIS_TXT)
    ANCHO = A4[0] - 4 * cm

    def P(t, st=celda):
        return Paragraph(t, st)

    def seccion(titulo):
        t = Table([[Paragraph(titulo, h1)]], colWidths=[ANCHO])
        t.setStyle(TableStyle([
            ("LINEBELOW", (0, 0), (-1, -1), 1.2, AZUL),
            ("LEFTPADDING", (0, 0), (-1, -1), 0),
            ("BOTTOMPADDING", (0, 0), (-1, -1), 4),
            ("TOPPADDING", (0, 0), (-1, -1), 0),
        ]))
        return t

    def tabla(filas, anchos, extra=None, centradas=()):
        data = []
        for i, f in enumerate(filas):
            fila = []
            for j, x in enumerate(f):
                if isinstance(x, str):
                    if i == 0:
                        fila.append(P(x, celda_cb if j in centradas else celda_b))
                    else:
                        fila.append(P(x, celda_c if j in centradas else celda))
                else:
                    fila.append(x)
            data.append(fila)
        t = Table(data, colWidths=anchos, repeatRows=1)
        est = [("GRID", (0, 0), (-1, -1), 0.4, BORDE),
               ("VALIGN", (0, 0), (-1, -1), "MIDDLE"),
               ("TOPPADDING", (0, 0), (-1, -1), 5),
               ("BOTTOMPADDING", (0, 0), (-1, -1), 5),
               ("LEFTPADDING", (0, 0), (-1, -1), 6),
               ("RIGHTPADDING", (0, 0), (-1, -1), 6),
               ("ROWBACKGROUNDS", (0, 1), (-1, -1), [colors.white, GRIS]),
               ("BACKGROUND", (0, 0), (-1, 0), AZUL)]
        t.setStyle(TableStyle(est + (extra or [])))
        return t

    def tabla_datos(filas, anchos):
        """Tabla clave/valor sin cabecera, con la primera columna resaltada."""
        data = [[P(f"<b>{k}</b>"), P(v)] for k, v in filas]
        t = Table(data, colWidths=anchos)
        t.setStyle(TableStyle([
            ("GRID", (0, 0), (-1, -1), 0.4, BORDE),
            ("BACKGROUND", (0, 0), (0, -1), AZUL_CLARO),
            ("VALIGN", (0, 0), (-1, -1), "MIDDLE"),
            ("TOPPADDING", (0, 0), (-1, -1), 7),
            ("BOTTOMPADDING", (0, 0), (-1, -1), 7),
            ("LEFTPADDING", (0, 0), (-1, -1), 8),
        ]))
        return t

    def kpis(items):
        n = len(items)
        w = ANCHO / n
        celdas = [[Table([[Paragraph(f'<font color="{col}">{v}</font>', kpi_num)],
                          [Paragraph(l, kpi_txt)]], colWidths=[w - 0.4 * cm],
                         style=TableStyle([("BOX", (0, 0), (-1, -1), 0.6, BORDE),
                                           ("BACKGROUND", (0, 0), (-1, -1), GRIS),
                                           ("TOPPADDING", (0, 0), (-1, -1), 6),
                                           ("BOTTOMPADDING", (0, 0), (-1, -1), 6)]))
                   for v, l, col in items]]
        t = Table(celdas, colWidths=[w] * n)
        t.setStyle(TableStyle([("LEFTPADDING", (0, 0), (-1, -1), 0),
                               ("RIGHTPADDING", (0, 0), (-1, -1), 0)]))
        return t

    e = []
    # ---------- Portada (pagina 1) ----------
    e += [Spacer(1, 9.5 * cm), seccion("Datos de la entrega"), Spacer(1, 0.4 * cm)]
    e.append(tabla_datos([
        ("Proyecto", "BarberManager: app Android (Kotlin/Room/Retrofit) + servidor REST (Ktor/MySQL)"),
        ("Fecha de ejecución", fecha),
        ("Alcance evaluado", "Módulos principales: autenticación, catálogo, barberos, horarios, "
                             "citas, notificaciones y seguridad"),
        ("Pruebas ejecutadas", f"{total} casos automáticos · {n_pass} correctos · "
                               f"{n_fail} fallidos · {n_skip} omitidos"),
        ("Registro generado", "docs/logs/ejecucion_pruebas.log (formato pipe-delimited)"),
        ("Modalidad", MODALIDAD),
    ], [4.2 * cm, ANCHO - 4.2 * cm]))
    e += [Spacer(1, 0.6 * cm),
          Paragraph("Reporte impreso: portada + 3 páginas. Se describen las pruebas configuradas, "
                    "los logs obtenidos de su ejecución y el uso de esos registros para evaluar "
                    "niveles de servicio.", nota),
          PageBreak()]

    # ---------- Pagina 2: Resumen + pruebas ----------
    estado = "sin fallos" if n_fail == 0 else f"con {n_fail} fallo(s)"
    e += [Spacer(1, 0.5 * cm), seccion("1. Resumen ejecutivo"), Spacer(1, 0.3 * cm),
          Paragraph(
              "La app Android y el servidor REST exponen los módulos principales de la barbería. "
              "Sobre esa implementación se configuraron pruebas automáticas que verifican la "
              "disponibilidad (las suites se ejecutan y completan) y la funcionalidad (cada caso "
              f"comprueba una regla de negocio). La ejecución del {fecha} completó {total} casos "
              f"con {n_pass} resultados correctos y {n_fail} fallos ({estado}) en "
              f"{fmt_s(seg_total)} s de tiempo de prueba, y produjo un log estructurado por caso.",
              normal),
          Spacer(1, 0.4 * cm),
          kpis([(str(total), "casos ejecutados", "#1F3A5F"),
                (str(n_pass), "PASS", "#1B7F3B"),
                (str(n_fail), "FAIL", "#B42318" if n_fail else "#1B7F3B"),
                (f"{fmt_s(seg_total)} s", "tiempo total", "#1F3A5F")]),
          Spacer(1, 0.7 * cm),
          seccion("2. Pruebas automáticas implementadas"), Spacer(1, 0.3 * cm)]
    filas = [["Módulo", "Suite de prueba", "Casos", "Qué verifica"]]
    for (mod, suite), cs in por_suite.items():
        filas.append([mod.capitalize(), suite, str(len(cs)), SUITES.get((mod, suite), "—")])
    pa = sum(c["res"] == "PASS" for c in por_mod["app"])
    ps = sum(c["res"] == "PASS" for c in por_mod["servidor"])
    filas.append(["<b>Total</b>", f"<b>{n_suites} suites</b>", f"<b>{total}</b>",
                  f"<b>{pa} PASS app + {ps} PASS servidor · {n_pass} PASS</b>"])
    e.append(tabla(filas, [2.3 * cm, 5.6 * cm, 1.5 * cm, ANCHO - 9.4 * cm], centradas=(2,),
                   extra=[("BACKGROUND", (0, -1), (-1, -1), AZUL_CLARO)]))
    e += [Spacer(1, 0.4 * cm), Paragraph(
        "<b>Frameworks:</b> JUnit 4.13.2 y kotlinx-coroutines-test en la app; kotlin-test con "
        "motor JUnit 4 en el servidor. Los DAOs se sustituyen por fakes en memoria, por lo que "
        "las pruebas son deterministas y no requieren dispositivo ni base de datos externa. La "
        "prueba de interfaz FlujoAdministradorTest (Espresso: inicio de sesión, alta de una "
        "especialidad y cierre de sesión) requiere el emulador y se ejecuta desde Android "
        "Studio; sus resultados se registran en docs/logs/registro_completo.txt.", nota), PageBreak()]

    # ---------- Pagina 3: Configuracion + Logs ----------
    e += [Spacer(1, 0.5 * cm), seccion("3. Configuración y ejecución"), Spacer(1, 0.3 * cm),
          Paragraph("El script <font face='Courier'>scripts/ejecutar_pruebas.py</font> lanza las "
                    "dos tareas Gradle y, a continuación, lee los informes JUnit XML generados "
                    "para producir el registro. La salida de Gradle se conserva en "
                    "<font face='Courier'>docs/logs/ejecucion_gradle.log</font> para depuración.",
                    normal), Spacer(1, 0.3 * cm)]
    bloque = Table([[Paragraph("$ python scripts/ejecutar_pruebas.py<br/>"
                               "$ python scripts/ejecutar_pruebas.py --solo-log "
                               "&nbsp;# regenera el log desde los XML", codigo)]],
                   colWidths=[ANCHO])
    bloque.setStyle(TableStyle([("BACKGROUND", (0, 0), (-1, -1), GRIS),
                                ("BOX", (0, 0), (-1, -1), 0.5, BORDE),
                                ("LINEBEFORE", (0, 0), (0, -1), 3, AZUL),
                                ("LEFTPADDING", (0, 0), (-1, -1), 10),
                                ("TOPPADDING", (0, 0), (-1, -1), 7),
                                ("BOTTOMPADDING", (0, 0), (-1, -1), 7)]))
    e += [bloque, Spacer(1, 0.7 * cm), seccion("4. Logs generados"), Spacer(1, 0.3 * cm),
          Paragraph("Formato: una línea por caso con campos separados por el carácter pipe «|», "
                    "más tres líneas de resumen. Es legible para una persona y procesable con "
                    "grep, Excel o un script. Cada línea conserva la marca de tiempo UTC del XML "
                    "de JUnit, el módulo, la suite, el caso, el resultado (PASS/FAIL/SKIP) y la "
                    "duración en milisegundos.", normal), Spacer(1, 0.3 * cm),
          Paragraph("<b>Campos:</b> timestamp | módulo | suite | caso | resultado | duración_ms",
                    celda), Spacer(1, 0.3 * cm),
          Paragraph("<b>Extracto real del log</b> (el registro completo del sistema está en "
                    "<font face='Courier'>docs/logs/registro_completo.txt</font> y en "
                    "<font face='Courier'>docs/registro_logs.pdf</font>):", celda),
          Spacer(1, 0.2 * cm)]

    fuente, tam = "Courier", 7.0
    max_ancho = ANCHO - 20
    lineas_ext = []
    for c in casos[:6]:
        pre = f'{c["ts"]}|{c["mod"]}|{c["suite"]}|'
        post = f'|{c["res"]}|{c["ms"]:.1f}'
        caso = c["caso"]
        while stringWidth(pre + caso + post, fuente, tam) > max_ancho and len(caso) > 4:
            caso = caso[:-4] + "..." if not caso.endswith("...") else caso[:-4] + "..."
        lineas_ext.append(esc(pre + caso + post))
    lineas_ext.append(f"<b>RESUMEN|global|{n_suites} suites|{total} casos|{n_pass} PASS|"
                      f"{n_fail} FAIL|{n_skip} SKIP|{fmt_s(seg_total)} s</b>")
    cod_chico = ParagraphStyle("cch", parent=codigo, fontSize=tam, leading=10.5)
    ext = Table([[Paragraph("<br/>".join(lineas_ext), cod_chico)]], colWidths=[ANCHO])
    ext.setStyle(TableStyle([("BACKGROUND", (0, 0), (-1, -1), GRIS),
                             ("BOX", (0, 0), (-1, -1), 0.5, BORDE),
                             ("LINEBEFORE", (0, 0), (0, -1), 3, AZUL),
                             ("LEFTPADDING", (0, 0), (-1, -1), 10),
                             ("TOPPADDING", (0, 0), (-1, -1), 8),
                             ("BOTTOMPADDING", (0, 0), (-1, -1), 8)]))
    e += [ext, Spacer(1, 0.3 * cm),
          Paragraph("Ubicación: docs/logs/ejecucion_pruebas.log. Ejemplo de consulta en "
                    'revisión: <font face="Courier">grep "|servidor|" ejecucion_pruebas.log</font> '
                    "muestra únicamente los casos del API.", nota), PageBreak()]

    # ---------- Pagina 4: SLI/SLO + demo + limitaciones ----------
    disp = 100 * n_pass / total
    tasa = 100 * n_fail / total
    totales = {k: sum(c["ms"] for c in v) / 1000 for k, v in por_suite.items()}
    media_global = sum(totales.values()) / len(totales)
    lenta_k = max(totales, key=totales.get)
    lento = f"media {fmt_s(media_global)} s/suite; la más lenta: {lenta_k[1]} ({fmt_s(totales[lenta_k])} s)"

    def ok(cond, txt):
        col = "#1B7F3B" if cond else "#B42318"
        return Paragraph(f'<font color="{col}"><b>{txt}</b></font>', celda)

    filas = [["SLI", "Cómo se calcula del log", "SLO", "Resultado"],
             ["Disponibilidad funcional", "% de casos PASS sobre el total", "&gt;= 95 %",
              ok(disp >= 95, f"{disp:.1f} %".replace(".", ","))],
             ["Tasa de fallos", "(FAIL + ERROR) / total", "&lt;= 5 %",
              ok(tasa <= 5, f"{tasa:.1f} %".replace(".", ","))],
             ["Tiempo de respuesta de pruebas", "Duración total de cada suite, promediada",
              "&lt; 1 s", ok(media_global < 1, lento)],
             ["Cobertura de módulos", "Suites ejecutadas / previstas", f"{previstas} de {previstas}",
              ok(ejecutadas_previstas == previstas, f"{ejecutadas_previstas} de {previstas}")],
             ["Frescura de la evidencia", "Antigüedad del último timestamp", "&lt;= 24 h",
              ok(edad_h <= 24, f"{fecha} (hace {edad_h:.1f} h)".replace(".", ","))]]
    e += [Spacer(1, 0.5 * cm), seccion("5. Uso de los logs para evaluar niveles de servicio"),
          Spacer(1, 0.3 * cm),
          Paragraph("Los registros se emplean como indicadores de nivel de servicio (SLI). Al "
                    "compararlos con los objetivos (SLO) acordados, la revisión pasa de «la app "
                    "abre» a una evidencia medible por módulo:", normal), Spacer(1, 0.3 * cm),
          tabla(filas, [3.6 * cm, 4.4 * cm, 2.4 * cm, ANCHO - 10.4 * cm])]
    if n_fail:
        fallos = "; ".join(f'{c["mod"]}/{c["suite"]}: {esc(c["caso"])}' for c in casos
                           if c["res"] == "FAIL")
        e.append(Paragraph(f"<b>Casos fallidos en esta ejecución:</b> {fallos}", normal))
    e += [Spacer(1, 0.3 * cm), Paragraph(
        "La disponibilidad del sistema se infiere de que las suites de disponibilidad y "
        "seguridad terminan sin errores. Si en una ejecución futura apareciera un FAIL, el log "
        "identifica el módulo y el caso exactos, permitiendo reportar incumplimiento del SLO y "
        "abrir la corrección antes de la revisión.", nota),
        Spacer(1, 0.7 * cm), seccion("6. Demostración durante la revisión"), Spacer(1, 0.3 * cm)]
    pasos = [("1", "Ejecutar <font face='Courier'>python scripts/ejecutar_pruebas.py</font> "
                   "en presencia del docente."),
             ("2", "Mostrar las tres líneas RESUMEN del log y filtrar por módulo «app» y «servidor»."),
             ("3", "Correr FlujoAdministradorTest en el emulador: inicia sesión, agrega una "
                   "especialidad y cierra la sesión al terminar."),
             ("4", "Hacer una acción a mano en la app y abrir registro_completo.txt para ver "
                   "que quedó registrada junto con las pruebas.")]
    tp = Table([[Paragraph(f'<font color="white"><b>{n}</b></font>', celda_c), P(t, normal)]
                for n, t in pasos], colWidths=[0.8 * cm, ANCHO - 0.8 * cm])
    tp.setStyle(TableStyle([("BACKGROUND", (0, 0), (0, -1), AZUL),
                            ("LINEBELOW", (0, 0), (-1, -2), 0.4, BORDE),
                            ("LINEBELOW", (0, -1), (-1, -1), 0.4, BORDE),
                            ("VALIGN", (0, 0), (-1, -1), "MIDDLE"),
                            ("LINEAFTER", (0, 0), (0, -1), 3, colors.white),
                            ("TOPPADDING", (0, 0), (-1, -1), 6),
                            ("BOTTOMPADDING", (0, 0), (-1, -1), 6)]))
    e += [tp, Spacer(1, 0.7 * cm), seccion("7. Limitaciones conocidas"), Spacer(1, 0.3 * cm),
          Paragraph("• La prueba de interfaz (Espresso) no se ejecuta sin emulador/dispositivo.<br/>"
                    "• No hay pruebas HTTP de integración con ktor-server-test-host (dependencia "
                    "declarada).<br/>"
                    "• No se mide cobertura de código con JaCoCo; la cobertura reportada es de "
                    "módulos, no de líneas.", normal)]

    doc = SimpleDocTemplate(SALIDA_REPORTE, pagesize=A4, leftMargin=2 * cm, rightMargin=2 * cm,
                            topMargin=2 * cm, bottomMargin=2.2 * cm,
                            title="BarberManager - Reporte de pruebas automáticas")
    doc.build(e, onFirstPage=portada_y_pie, onLaterPages=portada_y_pie)
    if doc.page != 4:
        print(f"AVISO: el reporte quedó en {doc.page} páginas (esperado: portada + 3 = 4).")
    print(f"PDF generado: {os.path.relpath(SALIDA_REPORTE, RAIZ)} ({doc.page} páginas)")


# ======================================================================
#  REGISTRO DE LOGS (solo los logs, sin analisis)
# ======================================================================
def generar_registro_logs(lineas_pruebas):
    """PDF con puros logs: el registro unico del sistema si existe; si no, el log de pruebas."""
    nombre = os.path.relpath(LOG, RAIZ)
    lineas = lineas_pruebas
    if os.path.exists(REGISTRO):
        with open(REGISTRO, encoding="utf-8") as f:
            lineas = [l.rstrip("\n") for l in f if l.strip()]
        nombre = os.path.relpath(REGISTRO, RAIZ)
    _escribir_registro_pdf(lineas, nombre)


def _escribir_registro_pdf(lineas, nombre):
    ss = getSampleStyleSheet()
    base = ParagraphStyle("log", parent=ss["Normal"], fontName="Courier", fontSize=7,
                          leading=9.6, leftIndent=14, firstLineIndent=-14,
                          textColor=colors.HexColor("#1D2939"))
    resumen = ParagraphStyle("logr", parent=base, fontName="Courier-Bold")
    w, h = landscape(A4)

    def pie(canvas, doc):
        canvas.saveState()
        canvas.setFont("Helvetica", 8)
        canvas.setFillColor(GRIS_TXT)
        canvas.drawString(1.5 * cm, h - 1.0 * cm,
                          f"BarberManager · {nombre} "
                          "(timestamp|módulo|componente|evento|resultado|detalle)")
        canvas.setStrokeColor(BORDE)
        canvas.line(1.5 * cm, h - 1.25 * cm, w - 1.5 * cm, h - 1.25 * cm)
        canvas.drawRightString(w - 1.5 * cm, 0.9 * cm, f"Página {doc.page}")
        canvas.restoreState()

    color = {"PASS": "#1B7F3B", "OK": "#1B7F3B", "FAIL": "#B42318", "ERROR": "#B42318",
             "SKIP": "#B54708", "INFO": "#667085"}
    e = []
    for linea in lineas:
        partes = linea.split("|")
        if len(partes) == 6 and partes[4] in color:
            ts, mod, suite, caso, res, ms = partes
            txt = (f'{esc(ts)}|{esc(mod)}|{esc(suite)}|{esc(caso)}|'
                   f'<font color="{color[res]}"><b>{res}</b></font>|{esc(ms)}')
            e.append(Paragraph(txt, base))
        elif partes[0] == "RESUMEN":
            e.append(Spacer(1, 3))
            e.append(Paragraph(esc(linea), resumen))
        else:
            e.append(Paragraph(esc(linea), base))

    doc = SimpleDocTemplate(SALIDA_LOGS, pagesize=landscape(A4), leftMargin=1.5 * cm,
                            rightMargin=1.5 * cm, topMargin=1.7 * cm, bottomMargin=1.5 * cm,
                            title="BarberManager - Registro de logs de pruebas")
    doc.build(e, onFirstPage=pie, onLaterPages=pie)
    print(f"PDF generado: {os.path.relpath(SALIDA_LOGS, RAIZ)} ({doc.page} páginas)")


def main():
    lineas = leer_lineas_log()
    casos = leer_casos(lineas)
    generar_reporte(casos)
    generar_registro_logs(lineas)


if __name__ == "__main__":
    main()
