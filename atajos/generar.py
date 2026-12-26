#!/usr/bin/env python3
"""Crea los atajos de las gafas sin firmar. Uso: python3 generar.py CARPETA

iOS solo instala atajos firmados. Firmarlos exige un Mac con iCloud (shortcuts sign --mode anyone);
los de esta carpeta los firmó sign.shortcuty.app.
"""
import pathlib, plistlib, sys, uuid

ENTRADA = {"Type": "ExtensionInput"}
# iOS no dice si las gafas están conectadas: este archivo existe solo mientras lo están.
PUESTAS = "puestas.txt"


class Atajo:
    def __init__(self, nombre):
        self.nombre, self.pasos = nombre, []

    def paso(self, accion, salida=None, **parametros):
        """Añade una acción y devuelve la referencia a su resultado."""
        # Identificadores fijos: el mismo código genera siempre el mismo archivo.
        uid = str(uuid.uuid5(uuid.NAMESPACE_URL, f"gafas/{self.nombre}/{len(self.pasos)}")).upper()
        if salida:
            parametros["UUID"] = uid
        self.pasos.append({"WFWorkflowActionIdentifier": "is.workflow.actions." + accion, "WFWorkflowActionParameters": parametros})
        return {"Type": "ActionOutput", "OutputName": salida, "OutputUUID": uid}

    def si(self, ref, dentro, si_no=None, vacio=False):
        """Si `ref` tiene algún valor (o está `vacio`), ejecuta `dentro`; si no, `si_no`.

        No compara textos: iOS falla al comparar un valor sacado de un diccionario.
        """
        grupo = str(uuid.uuid5(uuid.NAMESPACE_URL, f"gafas/{self.nombre}/si/{len(self.pasos)}")).upper()
        self.paso("conditional", GroupingIdentifier=grupo, WFControlFlowMode=0, WFInput={"Type": "Variable", "Variable": var(ref)}, WFCondition=101 if vacio else 100)
        dentro()
        if si_no:
            self.paso("conditional", GroupingIdentifier=grupo, WFControlFlowMode=1)
            si_no()
        self.paso("conditional", GroupingIdentifier=grupo, WFControlFlowMode=2)

    def leer_archivo(self, ruta):
        return self.paso("documentpicker.open", "Archivo", WFGetFilePath=ruta, WFFileErrorIfNotFound=False)

    def guardar(self, ruta, ref):
        self.paso("documentpicker.save", "Archivo guardado", WFInput=var(ref), WFAskWhereToSave=False, WFFileDestinationPath=ruta, WFSaveFileOverwrite=True)

    def borrar(self, ruta):
        archivo = self.leer_archivo(ruta)
        self.si(archivo, lambda: self.paso("file.delete", WFInput=var(archivo), WFDeleteImmediatelyDelete=True))

    def texto(self, *partes):
        return self.paso("gettext", "Texto", WFTextActionText=texto(*partes))

    def diccionario(self, ref):
        return self.paso("detect.dictionary", "Diccionario", WFInput=var(ref))

    def valor(self, dicc, clave):
        return self.paso("getvalueforkey", "Valor del diccionario", WFGetDictionaryValueType="Value", WFDictionaryKey=clave, WFInput=var(dicc))

    def solo_con_gafas(self, aviso=None):
        """Termina el atajo si las gafas no están conectadas."""
        def terminar():
            if aviso:
                self.avisar(aviso)
            self.paso("exit")
        self.si(self.leer_archivo(PUESTAS), terminar, vacio=True)

    def volumen(self, ref):
        self.solo_con_gafas()
        self.paso("setvolume", WFVolumeSetting="Media", WFVolume=var(ref))

    def decir(self, *partes):
        self.solo_con_gafas()
        self.paso("speaktext", WFText=texto(*partes), WFSpeakTextWait=True, WFSpeakTextLanguage="es-ES")

    def decir_lineas(self, ref):
        """Línea a línea, para callarse si las gafas se apagan a medias."""
        grupo = str(uuid.uuid5(uuid.NAMESPACE_URL, f"gafas/{self.nombre}/repetir/{len(self.pasos)}")).upper()
        lineas = self.paso("text.split", "Líneas", text=var(ref), WFTextSeparator="New Lines")
        self.paso("repeat.each", GroupingIdentifier=grupo, WFControlFlowMode=0, WFInput=var(lineas))
        linea = {"Type": "Variable", "VariableName": "Repeat Item"}
        self.si(linea, lambda: self.decir(linea))
        self.paso("repeat.each", GroupingIdentifier=grupo, WFControlFlowMode=2)

    def avisar(self, mensaje):
        self.paso("notification", WFNotificationActionTitle="Gafas", WFNotificationActionBody=mensaje, WFNotificationActionSound=False)

    def ajustes(self, avisar=True):
        """Lee lo que guardó la app. Sin ajustes guardados, termina."""
        archivo = self.leer_archivo("gafas.txt")
        def falta():
            if avisar:
                self.avisar("Abre la app de las gafas y pulsa Aplicar.")
            self.paso("exit")
        self.si(archivo, falta, vacio=True)
        return self.diccionario(self.texto(archivo))

    def archivo(self):
        return {
            "WFWorkflowName": self.nombre, "WFWorkflowActions": self.pasos, "WFWorkflowClientVersion": "1145.8",
            "WFWorkflowMinimumClientVersion": 900, "WFWorkflowMinimumClientVersionString": "900",
            "WFWorkflowIcon": {"WFWorkflowIconGlyphNumber": 59764, "WFWorkflowIconStartColor": 4271458815},
            "WFWorkflowImportQuestions": [], "WFWorkflowTypes": [], "WFQuickActionSurfaces": [],
            "WFWorkflowInputContentItemClasses": ["WFStringContentItem"], "WFWorkflowOutputContentItemClasses": [],
            "WFWorkflowHasShortcutInputVariables": "ExtensionInput" in str(self.pasos), "WFWorkflowHasOutputFallback": False,
        }


def var(ref):
    return {"Value": ref, "WFSerializationType": "WFTextTokenAttachment"}


def texto(*partes):
    """Une texto y referencias. Todo el texto fijo es del plano básico: len() coincide con lo que cuenta iOS."""
    cadena, refs = "", {}
    for p in partes:
        if isinstance(p, dict):
            refs[f"{{{len(cadena)}, 1}}"] = p
            p = "\ufffc"
        cadena += p
    return {"Value": {"string": cadena, "attachmentsByRange": refs}, "WFSerializationType": "WFTextTokenString"} if refs else cadena


def configurar():
    a = Atajo("Configurar gafas")
    def aplicar():
        recibido = a.texto(ENTRADA)
        a.guardar("gafas.txt", recibido)
        a.solo_con_gafas("Guardado. Se aplicará al conectar las gafas.")
        a.volumen(a.valor(a.diccionario(recibido), "volumenMusica"))
        a.avisar("Gafas configuradas")
    a.si(ENTRADA, aplicar, si_no=lambda: a.avisar("Abre la app de las gafas y pulsa Aplicar."))
    return a


def conectar():
    a = Atajo("Gafas al conectar")
    a.guardar(PUESTAS, a.texto("si"))
    d = a.ajustes()
    a.volumen(a.valor(d, "volumenVoz"))
    saludo = a.valor(d, "saludo")
    a.si(saludo, lambda: a.decir(saludo))
    def mensajes():
        archivo = a.leer_archivo("avisos.txt")
        def leer():
            guardados = a.texto(archivo)  # Copia: al apagar las gafas se borra el archivo.
            a.volumen(a.valor(d, "volumenAvisos"))
            a.decir("Tienes mensajes.")
            a.decir_lineas(guardados)
            a.borrar("avisos.txt")
        a.si(archivo, leer)
    a.si(a.valor(d, "alEncender"), mensajes)
    a.volumen(a.valor(d, "volumenMusica"))
    def musica():
        a.solo_con_gafas()
        a.paso("pausemusic", WFPlayPauseBehavior="Play")
    a.si(a.valor(d, "musica"), musica)
    # Lo que puede fallar (permisos, conexión) va al final: iOS detiene el atajo entero y la música ya está sonando.
    def extra(*partes):
        a.volumen(a.valor(d, "volumenVoz"))
        a.decir(*partes)
        a.volumen(a.valor(d, "volumenMusica"))
    a.si(a.valor(d, "bateria"), lambda: extra("Batería del iPhone: ", a.paso("getbatterylevel", "Batería", Subject="Battery Level"), " por ciento"))
    a.si(a.valor(d, "tiempo"), lambda: extra("Hoy hace ", a.paso("weather.currentconditions", "Tiempo")))
    def agenda():
        eventos = a.paso("getupcomingevents", "Eventos", WFDateSpecifier="Today", WFGetUpcomingItemCalendar="", WFGetUpcomingItemCount=10)
        a.si(eventos, lambda: extra("Hoy tienes: ", eventos))
    a.si(a.valor(d, "agenda"), agenda)
    return a


def desconectar():
    a = Atajo("Gafas al desconectar")
    a.solo_con_gafas()
    # La marca se borra lo primero, para que lo que esté a medias se pare cuanto antes.
    a.borrar(PUESTAS)
    a.paso("pausemusic", WFPlayPauseBehavior="Pause")
    a.borrar("avisos.txt")
    return a


def mensaje():
    """Recibe el texto de una notificación. Si su primera línea es el nombre de una app, respeta las apagadas en el perfil.

    Sin las gafas no suena nada: como mucho, guarda el mensaje para leerlo al conectarlas.
    """
    a = Atajo("Gafas mensaje")
    recibido = a.texto(ENTRADA)
    d = a.ajustes(avisar=False)
    lineas = a.paso("text.split", "Líneas", text=var(recibido), WFTextSeparator="New Lines")
    app = a.paso("getitemfromlist", "App", WFInput=var(lineas), WFItemSpecifier="First Item")
    a.si(a.valor(d, texto("sin ", app)), lambda: a.paso("exit"))
    def al_llegar():
        a.volumen(a.valor(d, "volumenAvisos"))
        a.decir_lineas(recibido)
        a.volumen(a.valor(d, "volumenMusica"))
    guardar = lambda: a.paso("file.append", WFInput=texto(recibido), WFFilePath="avisos.txt", WFAppendFileWriteMode="Append", WFAppendOnNewLine=True)
    a.si(a.leer_archivo(PUESTAS), lambda: a.si(a.valor(d, "alLlegar"), al_llegar), si_no=lambda: a.si(a.valor(d, "alEncender"), guardar))
    return a


ATAJOS = [configurar, conectar, desconectar, mensaje]

if __name__ == "__main__":
    carpeta = pathlib.Path(sys.argv[1])
    carpeta.mkdir(parents=True, exist_ok=True)
    for crear in ATAJOS:
        a = crear()
        with open(carpeta / f"{a.nombre}.shortcut", "wb") as f:
            plistlib.dump(a.archivo(), f, fmt=plistlib.FMT_BINARY)
        print(f"{a.nombre}: {len(a.pasos)} acciones")
