#!/usr/bin/env python3
"""Crea los atajos de las gafas sin firmar. Uso: python3 generar.py CARPETA

iOS solo instala atajos firmados: los firma .github/workflows/firmar.yml.
"""
import pathlib, plistlib, sys, uuid

ENTRADA = {"Type": "ExtensionInput"}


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

    def si(self, ref, dentro, igual=None, si_no=None):
        """Si `ref` es `igual` (o tiene algún valor), ejecuta `dentro`; si no, `si_no`."""
        grupo = str(uuid.uuid5(uuid.NAMESPACE_URL, f"gafas/{self.nombre}/si/{len(self.pasos)}")).upper()
        condicion = {"WFCondition": 100} if igual is None else {"WFCondition": 4, "WFConditionalActionString": igual}
        self.paso("conditional", GroupingIdentifier=grupo, WFControlFlowMode=0, WFInput={"Type": "Variable", "Variable": var(ref)}, **condicion)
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

    def volumen(self, ref):
        self.paso("setvolume", WFVolumeSetting="Media", WFVolume=var(ref))

    def decir(self, *partes):
        self.paso("speaktext", WFText=texto(*partes), WFSpeakTextWait=True, WFSpeakTextLanguage="es-ES")

    def avisar(self, mensaje):
        self.paso("notification", WFNotificationActionTitle="Gafas", WFNotificationActionBody=mensaje, WFNotificationActionSound=False)

    def ajustes(self):
        """Lee lo que guardó la app. Sin ajustes guardados, avisa y termina."""
        archivo = self.leer_archivo("gafas.txt")
        def falta():
            self.avisar("Abre la app de las gafas y pulsa Aplicar.")
            self.paso("exit")
        self.si(archivo, lambda: None, si_no=falta)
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
        a.volumen(a.valor(a.diccionario(recibido), "volumenMusica"))
        a.avisar("Gafas configuradas")
    a.si(ENTRADA, aplicar, si_no=lambda: a.avisar("Abre la app de las gafas y pulsa Aplicar."))
    return a


def conectar():
    a = Atajo("Gafas al conectar")
    d = a.ajustes()
    a.guardar("puestas.txt", a.texto("si"))
    a.volumen(a.valor(d, "volumenVoz"))
    saludo = a.valor(d, "saludo")
    a.si(saludo, lambda: a.decir(saludo))
    a.si(a.valor(d, "tiempo"), lambda: a.decir("Hoy hace ", a.paso("weather.currentconditions", "Tiempo")), "si")
    def agenda():
        eventos = a.paso("getupcomingevents", "Eventos", WFDateSpecifier="Today", WFGetUpcomingItemCalendar="", WFGetUpcomingItemCount=10)
        a.si(eventos, lambda: a.decir("Hoy tienes: ", eventos))
    a.si(a.valor(d, "agenda"), agenda, "si")
    a.si(a.valor(d, "bateria"), lambda: a.decir("Batería del iPhone: ", a.paso("getbatterylevel", "Batería", Subject="Battery Level"), " por ciento"), "si")
    def mensajes():
        archivo = a.leer_archivo("avisos.txt")
        def leer():
            a.volumen(a.valor(d, "volumenAvisos"))
            a.decir("Tienes mensajes. ", archivo)
            a.paso("file.delete", WFInput=var(archivo), WFDeleteImmediatelyDelete=True)
        a.si(archivo, leer)
    a.si(a.valor(d, "avisos"), mensajes, "encender")
    a.volumen(a.valor(d, "volumenMusica"))
    a.si(a.valor(d, "musica"), lambda: a.paso("pausemusic", WFPlayPauseBehavior="Play"), "si")
    return a


def desconectar():
    a = Atajo("Gafas al desconectar")
    a.paso("pausemusic", WFPlayPauseBehavior="Pause")
    a.borrar("puestas.txt")
    a.borrar("avisos.txt")
    return a


def mensaje():
    """Recibe un texto cuya primera línea es el nombre de la app y el resto, el mensaje."""
    a = Atajo("Gafas mensaje")
    recibido = a.texto(ENTRADA)
    d = a.ajustes()
    lineas = a.paso("text.split", "Líneas", text=var(recibido), WFTextSeparator="New Lines")
    app = a.paso("getitemfromlist", "App", WFInput=var(lineas), WFItemSpecifier="First Item")
    a.si(a.valor(d, texto(app)), lambda: a.paso("exit"), "no")
    modo = a.valor(d, "avisos")
    a.si(modo, lambda: a.paso("file.append", WFInput=texto(recibido), WFFilePath="avisos.txt", WFAppendFileWriteMode="Append", WFAppendOnNewLine=True), "encender")
    def al_llegar():
        def leer():
            a.volumen(a.valor(d, "volumenAvisos"))
            a.decir(recibido)
            a.volumen(a.valor(d, "volumenMusica"))
        a.si(a.leer_archivo("puestas.txt"), leer)
    a.si(modo, al_llegar, "momento")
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
