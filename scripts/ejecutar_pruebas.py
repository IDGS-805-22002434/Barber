#!/usr/bin/env python3
"""Ejecuta las pruebas de BarberManager (app + servidor) y genera un log estructurado.

Uso:
    python scripts/ejecutar_pruebas.py              # corre Gradle y genera el log
    python scripts/ejecutar_pruebas.py --solo-log   # regenera el log desde los XML ya existentes

Formato de cada caso:  timestamp|modulo|suite|caso|resultado|duracion_ms
Al final: 3 lineas RESUMEN (app, servidor, global).

Ademas, los casos se agregan al registro unico docs/logs/registro_completo.txt, donde el
servidor tambien escribe las acciones del sistema (peticiones HTTP, sesion, pantallas,
escrituras en la BD y pruebas de interfaz). Queda ordenado por hora.
    python scripts/ejecutar_pruebas.py --reiniciar-registro   # empieza el registro desde cero
"""
import argparse
import glob
import os
import subprocess
import sys
import xml.etree.ElementTree as ET

RAIZ = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
LOGS = os.path.join(RAIZ, "docs", "logs")
LOG_PRUEBAS = os.path.join(LOGS, "ejecucion_pruebas.log")
LOG_GRADLE = os.path.join(LOGS, "ejecucion_gradle.log")
REGISTRO = os.path.join(LOGS, "registro_completo.txt")

GRADLEW = "gradlew.bat" if os.name == "nt" else "./gradlew"

# (modulo, comando Gradle, carpeta con los XML de JUnit)
MODULOS = [
    ("app",
     [GRADLEW, ":app:cleanTestDebugUnitTest", ":app:testDebugUnitTest", "--continue"],
     os.path.join(RAIZ, "app", "build", "test-results", "testDebugUnitTest")),
    ("servidor",
     [GRADLEW, "-p", "server", "cleanTest", "test", "--continue"],
     os.path.join(RAIZ, "server", "build", "test-results", "test")),
]


def correr_gradle():
    os.makedirs(LOGS, exist_ok=True)
    with open(LOG_GRADLE, "w", encoding="utf-8") as salida:
        for modulo, cmd, _ in MODULOS:
            salida.write(f"\n===== {modulo}: {' '.join(cmd)} =====\n")
            salida.flush()
            print(f"Ejecutando pruebas de {modulo}...")
            proc = subprocess.run(cmd, cwd=RAIZ, stdout=salida,
                                  stderr=subprocess.STDOUT, shell=(os.name == "nt"))
            salida.write(f"\n(codigo de salida: {proc.returncode})\n")


def leer_xml(modulo, carpeta):
    casos = []
    for ruta in sorted(glob.glob(os.path.join(carpeta, "TEST-*.xml"))):
        suite = ET.parse(ruta).getroot()
        nombre_suite = suite.get("name", "").split(".")[-1]
        ts = suite.get("timestamp", "")
        for tc in suite.findall("testcase"):
            if tc.find("failure") is not None or tc.find("error") is not None:
                res = "FAIL"
            elif tc.find("skipped") is not None:
                res = "SKIP"
            else:
                res = "PASS"
            ms = float(tc.get("time", "0")) * 1000
            casos.append((ts, modulo, nombre_suite, tc.get("name", ""), res, ms))
    return casos


def resumen(etiqueta, casos):
    suites = len({(c[1], c[2]) for c in casos})
    p = sum(c[4] == "PASS" for c in casos)
    f = sum(c[4] == "FAIL" for c in casos)
    s = sum(c[4] == "SKIP" for c in casos)
    seg = sum(c[5] for c in casos) / 1000
    return f"RESUMEN|{etiqueta}|{suites} suites|{len(casos)} casos|{p} PASS|{f} FAIL|{s} SKIP|{seg:.3f} s"


def _clave_hora(linea):
    """Clave de orden: la marca de tiempo normalizada a milisegundos."""
    ts = linea.split("|", 1)[0].rstrip("Z")
    base, _, fraccion = ts.partition(".")
    return f"{base}.{(fraccion + '000')[:3]}"


def volcar_en_registro_completo(lineas_casos, todos):
    """Agrega los casos JUnit al registro unico (sin duplicar) y lo deja ordenado por hora."""
    existentes = []
    if os.path.exists(REGISTRO):
        with open(REGISTRO, encoding="utf-8") as f:
            existentes = [l.rstrip("\n") for l in f if l.strip()]
    ultimo_ts = max(c[0] for c in todos)
    fallos = sum(c[4] == "FAIL" for c in todos)
    pasan = sum(c[4] == "PASS" for c in todos)
    seg = sum(c[5] for c in todos) / 1000
    resumen_linea = (f"{ultimo_ts}|pruebas|RESUMEN|JUnit: {len(todos)} casos, {pasan} PASS, "
                     f"{fallos} FAIL|{'FAIL' if fallos else 'PASS'}|{seg:.3f} s")
    ya = set(existentes)
    nuevas = [l for l in lineas_casos + [resumen_linea] if l not in ya]
    todas = sorted(existentes + nuevas, key=_clave_hora)
    with open(REGISTRO, "w", encoding="utf-8") as f:
        f.write("\n".join(todas) + "\n")
    print(f"Registro unico: {os.path.relpath(REGISTRO, RAIZ)} ({len(todas)} lineas)")


def generar_log():
    todos, lineas = [], []
    por_modulo = {}
    for modulo, _, carpeta in MODULOS:
        casos = leer_xml(modulo, carpeta)
        por_modulo[modulo] = casos
        todos += casos
    if not todos:
        sys.exit("No se encontraron XML de pruebas. Corre primero sin --solo-log.")
    for ts, mod, suite, caso, res, ms in todos:
        lineas.append(f"{ts}|{mod}|{suite}|{caso}|{res}|{ms:.1f}")
    for modulo, casos in por_modulo.items():
        lineas.append(resumen(modulo, casos))
    lineas.append(resumen("global", todos))
    os.makedirs(LOGS, exist_ok=True)
    with open(LOG_PRUEBAS, "w", encoding="utf-8") as f:
        f.write("\n".join(lineas) + "\n")
    volcar_en_registro_completo(lineas[:len(todos)], todos)
    print("\n".join(lineas[-3:]))
    print(f"Log escrito en {os.path.relpath(LOG_PRUEBAS, RAIZ)}")
    return all(c[4] != "FAIL" for c in todos)


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--solo-log", action="store_true",
                    help="no ejecuta Gradle; regenera el log desde los XML")
    ap.add_argument("--reiniciar-registro", action="store_true",
                    help="borra docs/logs/registro_completo.txt antes de empezar")
    args = ap.parse_args()
    if args.reiniciar_registro and os.path.exists(REGISTRO):
        os.remove(REGISTRO)
    if not args.solo_log:
        correr_gradle()
    sys.exit(0 if generar_log() else 1)
