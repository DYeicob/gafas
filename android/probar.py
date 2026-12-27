#!/usr/bin/env python3
"""Prueba la app en un emulador ya arrancado: la usa como una persona y mira si Android tiene puesto el efecto."""
import atexit, re, subprocess, sys, time, xml.etree.ElementTree as X

PAQUETE = "io.github.dyeicob.gafas"


def adb(*a, bruto=False):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=60)
    return r.stdout if bruto else r.stdout.decode(errors="replace")


def nodos():
    for _ in range(8):
        adb("shell", "uiautomator", "dump", "/sdcard/u.xml")
        t = adb("shell", "cat", "/sdcard/u.xml")
        if t.startswith("<?xml"):
            return list(X.fromstring(t).iter("node"))
        time.sleep(1)
    raise SystemExit("no se puede leer la pantalla")


def buscar(texto):
    return next((n for n in nodos() if n.get("text", "").startswith(texto)), None)


def deslizar(bajar=True):
    ancho, alto = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1])
    a, b = int(alto * .75), int(alto * .3)
    adb("shell", "input", "swipe", str(ancho // 2), str(a if bajar else b), str(ancho // 2), str(b if bajar else a), "400")
    time.sleep(1)


def tocar(texto):
    for _ in range(4):
        n = buscar(texto)
        if n is not None:
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
            adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
            time.sleep(2)
            return
        deslizar()
    raise SystemExit(f"no aparece: {texto}")


def efectos():
    """Cuántas veces nombra Android cada efecto. Se compara con lo que había antes de activarlo."""
    t = adb("shell", "dumpsys", "media.audio_flinger")
    return {n: len(re.findall(n, t)) for n in ("Dynamics Processing", "Equalizer")}


def registro():
    return [l.split("estado: ")[1].strip() for l in adb("logcat", "-d", "-s", "Gafas:I").splitlines() if "estado: " in l]


def foto(n):
    open(f"{n}.png", "wb").write(adb("exec-out", "screencap", "-p", bruto=True))


def comprobar(que, ok):
    print(("BIEN  " if ok else "MAL   ") + que, flush=True)
    fallos.append(que) if not ok else None


def guardar():
    open("registro.txt", "w").write(adb("logcat", "-d", "-s", "Gafas:V", "AudioEffect:V", "AndroidRuntime:E"))
    open("audio.txt", "w").write(adb("shell", "dumpsys", "media.audio_flinger"))


fallos = []
atexit.register(guardar)  # También si la prueba se para a medias.
print("Android", adb("shell", "getprop", "ro.build.version.release").strip())
adb("logcat", "-c")
print(adb("install", "-r", sys.argv[1]).strip())
adb("shell", "pm", "grant", PAQUETE, "android.permission.POST_NOTIFICATIONS")
adb("shell", "am", "start", "-W", "-n", PAQUETE + "/.Pantalla")
time.sleep(3)
comprobar("se abre", buscar("Bajar el sonido") is not None)
comprobar("dice que no hay gafas", buscar("Las gafas no están conectadas") is not None)
foto("1-inicio")
antes = efectos()
tocar("Bajar el sonido")
comprobar("sin gafas, espera y no baja nada", registro()[-1:] == ["Esperando a las gafas"])
tocar("Solo con las gafas")
print("efectos antes y después:", antes, efectos())
comprobar("método 1 aplicado", registro()[-1:] == ["Bajando el sonido 12 dB"] and efectos()["Dynamics Processing"] > antes["Dynamics Processing"])
foto("2-bajando")
tocar("Método 2")
comprobar("método 2 aplicado", registro()[-1:] == ["Bajando el sonido 12 dB"] and efectos()["Equalizer"] > antes["Equalizer"])
tocar("Método 3")
comprobar("método 3 pide reabrir la música", registro()[-1:] == ["Cierra tu app de música y vuelve a abrirla"])
adb("shell", "am", "broadcast", "-a", "android.media.action.OPEN_AUDIO_EFFECT_CONTROL_SESSION", "--ei", "android.media.extra.AUDIO_SESSION", "4242")
time.sleep(2)
print("método 3 con una sesión:", registro()[-1:])
foto("3-metodos")
tocar("Método 1")
adb("shell", "input", "keyevent", "HOME")
time.sleep(2)
comprobar("sigue en segundo plano", "Servicio" in adb("shell", "dumpsys", "activity", "services", PAQUETE))
adb("shell", "am", "start", "-W", "-n", PAQUETE + "/.Pantalla")
for _ in range(3):
    deslizar(bajar=False)
tocar("Bajar el sonido")
comprobar("al apagarlo se cierra y suelta el sonido", registro()[-1:] == ["Apagado"] and efectos() == antes)
errores = [l for l in adb("logcat", "-d", "-b", "crash").splitlines() if PAQUETE in l]
comprobar("sin cierres inesperados", not errores)
print("\n".join(errores[:20]), "\n".join(registro()), sep="\n")
sys.exit(1 if fallos else 0)
