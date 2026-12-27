#!/usr/bin/env python3
"""Prueba la app en un emulador ya arrancado, usándola como una persona. Uso: probar.py NUEVA.apk [ANTERIOR.apk]"""
import atexit, json, re, subprocess, sys, time, xml.etree.ElementTree as X

PAQUETE = "io.github.dyeicob.gafas"
PREFS = f"/data/data/{PAQUETE}/shared_prefs/ajustes.xml"


def adb(*a, bruto=False, entrada=None):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=90, input=entrada)
    return r.stdout if bruto else (r.stdout + r.stderr).decode(errors="replace")


def nodos():
    for _ in range(8):
        adb("shell", "uiautomator", "dump", "/sdcard/u.xml")
        t = adb("shell", "cat", "/sdcard/u.xml")
        if t.startswith("<?xml"):
            return list(X.fromstring(t).iter("node"))
        time.sleep(1)
    raise SystemExit("no se puede leer la pantalla")


def buscar(texto):
    l = nodos()
    t = texto.lower()  # Android 10 pone los botones de los cuadros en mayúsculas.
    igual = [n for n in l if n.get("text", "").lower() == t] or [n for n in l if n.get("text", "").lower().startswith(t)]
    return igual[0] if igual else None


def deslizar(subir=False):
    ancho, alto = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1])
    a, b = (.38, .72) if subir else (.72, .38)
    adb("shell", "input", "swipe", str(ancho // 2), str(int(alto * a)), str(ancho // 2), str(int(alto * b)), "500")
    time.sleep(1)


def tocar(texto, subir=False):
    for _ in range(12):
        n = buscar(texto)
        if n is not None:
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
            adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
            time.sleep(1.5)
            return
        deslizar(subir)
    foto("no-aparece")
    raise SystemExit(f"no aparece: {texto}")


def efectos():
    """Cuántas veces nombra Android cada efecto. Se compara con lo que había antes de activarlo."""
    t = adb("shell", "dumpsys", "media.audio_flinger")
    return {n: len(re.findall(n, t)) for n in ("Dynamics Processing", "Equalizer")}


def registro():
    return [l.split(": ", 1)[1].strip() for l in adb("logcat", "-d", "-s", "Gafas:I").splitlines() if re.search(r"I Gafas\s*: ", l)]


def esperar(que, segundos=45, desde=0):
    """Lo registrado desde un punto, en cuanto aparece `que`."""
    fin = time.time() + segundos
    while time.time() < fin:
        l = registro()[desde:]
        if any(x.startswith(que) for x in l):
            return l
        time.sleep(1)
    return registro()[desde:]


def pasos(l):
    return [x[6:] for x in l if x.startswith("paso: ")]


def volumen(canal=3):
    for orden in (["cmd", "media_session"], ["media"]):
        m = re.search(r"volume is (\d+) in range \[\d+\.\.(\d+)\]", adb("shell", *orden, "volume", "--stream", str(canal), "--get"))
        if m:
            return int(m[1]), int(m[2])
    return -1, 15


def ajustar(perfil=None, **general):
    """Cambia los ajustes guardados con la app cerrada, como si se hubieran elegido antes."""
    adb("shell", "am", "force-stop", PAQUETE)
    r = X.fromstring(adb("shell", "cat", PREFS))
    n = r.find("string[@name='perfiles']")
    l = json.loads(n.text)
    l[0].update(perfil or {})
    n.text = json.dumps(l)
    for k, v in general.items():
        for viejo in r.findall(f"*[@name='{k}']"):
            r.remove(viejo)
        if isinstance(v, str):
            X.SubElement(r, "string", name=k).text = v
        else:
            X.SubElement(r, "boolean" if isinstance(v, bool) else "int", name=k, value=str(v).lower())
    adb("shell", f"cat > {PREFS}", entrada=X.tostring(r))
    abrir()


def abrir():
    adb("shell", "am", "start", "-W", "-n", PAQUETE + "/.Pantalla")
    time.sleep(3)


def mensaje(etiqueta, quien, texto):
    r = adb("shell", f"su 2000 cmd notification post -S bigtext -t {quien} {etiqueta} '{texto}'")
    time.sleep(1)
    t = adb("shell", "dumpsys", "notification", "--noredact")
    print("mensaje enviado:", r.strip()[:150], "|", re.findall(r"NotificationRecord\(\S+ pkg=\S+", t), "| lectura activa:", len(re.findall(r"ManagedServiceInfo.*dyeicob|Live.*\n.*dyeicob", t)))


def foto(n):
    open(f"{n}.png", "wb").write(adb("exec-out", "screencap", "-p", bruto=True))


def comprobar(que, ok, detalle=""):
    print(("BIEN  " if ok else "MAL   ") + que + ("" if ok else f"  {detalle}"), flush=True)
    if not ok:
        fallos.append(que)


def guardar():
    open("registro.txt", "w").write(adb("logcat", "-d", "-s", "Gafas:V", "AudioEffect:V", "AndroidRuntime:E", "TextToSpeech:V"))
    open("cierres.txt", "w").write(adb("logcat", "-d", "-b", "crash"))


fallos = []
atexit.register(guardar)  # También si la prueba se para a medias.
print("Android", adb("shell", "getprop", "ro.build.version.release").strip(), adb("root").strip())
time.sleep(3)
adb("wait-for-device")
adb("logcat", "-c")
if len(sys.argv) > 2:
    adb("install", sys.argv[2])
    abrir()
    adb("shell", "am", "force-stop", PAQUETE)
comprobar("se instala encima de la anterior", "Success" in adb("install", "-r", sys.argv[1]))
lee = "BIND_NOTIFICATION_LISTENER" in adb("shell", "dumpsys", "package", PAQUETE) or f"{PAQUETE}/.Avisos" in adb("shell", "dumpsys", "package", PAQUETE)
print("versión con lectura de mensajes:", lee)
comprobar("es la versión que toca", lee == ("mensajes" in sys.argv[1]))
for p in ("POST_NOTIFICATIONS", "BLUETOOTH_CONNECT", "READ_CALENDAR"):
    adb("shell", "pm", "grant", PAQUETE, "android.permission." + p)
abrir()
comprobar("se abre", buscar("App activada") is not None)
comprobar("dice que no hay gafas", buscar("Las gafas no están conectadas") is not None)
foto("1-encender")
antes = efectos()
tocar("App activada")
time.sleep(2)
comprobar("sin gafas, espera", "estado: Esperando a las gafas" in registro(), registro())
tocar("Controles")
comprobar("solo ofrece leer mensajes si puede", (buscar("Leer mis mensajes") is not None) == lee)
tocar("Decir hora y batería")
tocar("Preparar")
foto("4-preparar")
adb("shell", "cmd", "notification", "allow_listener", f"{PAQUETE}/{PAQUETE}.Avisos")
time.sleep(2)
mensaje("uno", "Ana", "textosecreto uno")
time.sleep(2)
comprobar("sin gafas no suena nada ni se toca el sonido", not pasos(registro()) and efectos() == antes, registro())

# A partir de aquí, el altavoz del emulador hace de gafas.
ajustar({"apps": ["com.android.shell"], "tiempo": True, "bateria": True}, soloGafas=False, ciudad="Madrid", activo=True)
hay = any(x.startswith("voz: lista") for x in esperar("voz: ", 15))
print("voz instalada en este Android:", hay)
comprobar("baja el sonido", any("12 dB más bajo" in x for x in registro()) and efectos()["Dynamics Processing"] > antes["Dynamics Processing"], registro())
print([x for x in registro() if x.startswith("voz: ")][-1:])
n = len(registro())
tocar("Probar ahora")
l = esperar("paso: reproducir", 80, n)
print("al encender:", l)
v, maximo = volumen()
comprobar("acaba poniendo la música a su volumen", pasos(l)[-2:] == ["volumen de la música", "reproducir"] and v == round(maximo * .25), f"{v} de {maximo}")
if hay:
    comprobar("lo dice todo en orden", pasos(l) == ["saludo", "batería del móvil"] + ["aviso de mensajes", "mensaje"] * lee + ["tiempo", "volumen de la música", "reproducir"], pasos(l))
    comprobar("la voz termina sola", "fin: dicho" in l and not any("sin respuesta" in x or "error" in x for x in l))
if hay and lee:
    n = len(registro())
    tocar("Probar ahora")
    comprobar("no repite mensajes ya leídos", "mensaje" not in pasos(esperar("paso: reproducir", 60, n)))
    ajustar({"mensajes": "momento"})
    esperar("voz: ", 15, n)
    time.sleep(2)
    n = len(registro())
    mensaje("dos", "Luis", "textosecreto dos")
    comprobar("lee un mensaje al llegar", pasos(esperar("fin: ", 30, n)) == ["mensaje"], registro()[n:])
comprobar("los mensajes no quedan en el registro", "textosecreto" not in adb("logcat", "-d", "-s", "Gafas:V"))

tocar("Al encender")  # La pestaña ya abierta vuelve arriba.
tocar("Voz")
if buscar("Móvil 2") is not None:
    n = len(registro())
    tocar("Móvil 2")
    l = esperar("fin: ", 30, n)
    comprobar("se puede elegir otra voz y suena", "fin: dicho" in l and "voz" in adb("shell", "cat", PREFS) and 'name="voz"' in adb("shell", "cat", PREFS), l)
    tocar("Listo")
    v = volumen()[0]
    comprobar("tras hablar vuelve el volumen de la música", v == round(maximo * .25), v)
if buscar("Listo") is not None:
    tocar("Listo")
tocar("Al encender")
n = len(registro())
tocar("Descargar 10 voces")
comprobar("se descargan las voces de IA", "voces de IA: descargadas" in esperar("voces de IA: ", 180, n), registro()[n:])
tocar("Al encender")
tocar("Voz")
foto("7-voz")
for q in ("IA 1", "IA 7"):
    n = len(registro())
    tocar(q, subir=q == "IA 1")  # La lista se abre por la voz que ya estaba elegida.
    l = esperar("fin: ", 60, n)
    print(q, l)
    comprobar(f"habla la {q}", "fin: dicho" in l and any(x.startswith("voz de IA lista") for x in l), l)
tocar("Listo")
v = volumen()[0]
comprobar("tras la voz de IA vuelve el volumen", v == round(maximo * .25), v)
tocar("Al encender")
n = len(registro())
tocar("Probar ahora")
l = esperar("paso: reproducir", 120, n)
print("con IA:", l)
# Si la web del tiempo falla las dos veces, la app se salta esa frase a propósito.
sin_red = sum(x.startswith("sin tiempo") for x in registro()[n:]) >= 2
print("la web del tiempo no contesta" if sin_red else "con el tiempo")
comprobar("saluda con la voz de IA y sigue la música", l.count("fin: dicho") >= (2 if sin_red else 3) and pasos(l)[-1:] == ["reproducir"] and not any("error" in x or "sin respuesta" in x for x in l), l)
apk = adb("shell", "pm", "path", PAQUETE).split(":", 1)[1].splitlines()[0].strip()
letras = adb("shell", f"CLASSPATH={apk} app_process / {PAQUETE}.Numeros 'Son las 18:04.' 'Es la 1:00, 21 grados y 80 %' 'Llama al 600123456'").splitlines()
comprobar("lee bien horas y números", letras[-3:] == ["Son las dieciocho y cuatro.", "Es la una en punto, veintiún grados y ochenta por ciento", "Llama al seis cero cero uno dos tres cuatro cinco seis"], letras)
tocar("Al encender")
tocar("Discreto")
time.sleep(1)
comprobar("cambia de perfil", any("Perfil Discreto, sonido 18 dB" in x for x in registro()) and volumen()[0] == round(maximo * .15), (registro()[-3:], volumen()))
tocar("Sonido")
foto("2-sonido")
n = len(registro())
tocar("Oír 1 kHz")
comprobar("suenan los tonos", "tono" in pasos(registro()[n:]))
tocar("Hacerlas pitar")
comprobar("pita a todo volumen", volumen()[0] == maximo and buscar("Parar") is not None, volumen())
foto("3-pitar")
tocar("Parar")
comprobar("al parar vuelve el volumen", volumen()[0] == round(maximo * .15), volumen())
tocar("Método de sonido")
tocar("Método 2")
comprobar("método 2", efectos()["Equalizer"] > antes["Equalizer"])
tocar("Método de sonido")
tocar("Método 1")

tocar("Controles")
foto("5-controles")
v = volumen()[0]
tocar("Subir")
sube = volumen()[0]
tocar("Bajar")
comprobar("sube y baja el volumen", sube == v + 1 and volumen()[0] == v, (v, sube, volumen()))
tocar("Al pulsar dos veces encendido")
foto("6-boton")
tocar("Decir hora y batería")
time.sleep(1)
n = len(registro())
r = adb("shell", "am", "start", "-a", "android.intent.action.VOICE_COMMAND", "-n", PAQUETE + "/.Orden")
time.sleep(3)
comprobar("responde al botón de asistente", "Error" not in r and (not hay or "información" in pasos(registro()[n:])), (r, registro()[n:]))

ajustar(None, tope=20)
time.sleep(2)
adb("shell", "cmd", "media_session", "volume", "--stream", "3", "--set", "12")
adb("shell", "media", "volume", "--stream", "3", "--set", "12")
time.sleep(2)
comprobar("no pasa del volumen máximo", volumen()[0] == round(maximo * .2), volumen())
if int(adb("shell", "getprop", "ro.build.version.sdk")) >= 31:
    for parte in (100, 0):
        ajustar(None, volLlamada=parte)
        time.sleep(2)
        n = len(registro())
        adb("emu", "gsm", "call", "5551234")
        time.sleep(4)
        adb("shell", "input", "keyevent", "CALL")
        l = esperar("llamada: canal 0", 15, n)
        time.sleep(3)
        v = volumen(0)
        print("llamada al", parte, "%:", v, [x for x in registro()[n:] if x.startswith("llamada")])
        comprobar(f"pone el volumen de la llamada al {parte} %", any(x.startswith("llamada: canal 0") for x in l) and (v[0] == v[1] if parte else 0 <= v[0] <= 1), v)
        adb("emu", "gsm", "cancel", "5551234")
        time.sleep(3)
adb("shell", "input", "keyevent", "HOME")
time.sleep(2)
comprobar("sigue en segundo plano", "Servicio" in adb("shell", "dumpsys", "activity", "services", PAQUETE))
abrir()
tocar("Al encender")
tocar("App activada")
time.sleep(2)
comprobar("al apagarla suelta el sonido", registro()[-1:] == ["estado: Apagada"] and efectos() == antes, (registro()[-2:], efectos(), antes))
cierres = [x for x in adb("logcat", "-d", "-b", "crash").splitlines() if "AndroidRuntime" in x]
comprobar("sin cierres inesperados", PAQUETE not in "".join(cierres), "\n".join(cierres[:25]))
print("RESULTADO:", "TODO BIEN" if not fallos else fallos)
sys.exit(1 if fallos else 0)
