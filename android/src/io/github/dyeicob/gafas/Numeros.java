package io.github.dyeicob.gafas;

import android.icu.text.MessageFormat;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Escribe con letras lo que las voces de IA no saben leer: horas, números y símbolos. */
final class Numeros {
    private Numeros() { }

    private static String letra(long n) { return new MessageFormat("{0,spellout}", new Locale("es")).format(new Object[]{n}); }

    private static String cambiar(String t, String patron, Function<Matcher, String> f) {
        Matcher m = Pattern.compile(patron).matcher(t);
        StringBuffer r = new StringBuffer();
        while (m.find()) m.appendReplacement(r, Matcher.quoteReplacement(f.apply(m)));
        return m.appendTail(r).toString();
    }

    static String conLetras(String t) {
        t = t.replaceAll("[\\p{So}\\p{Sk}\\p{Cs}\\p{Co}\\p{Cn}\\uFE0F\\u200D]", " ").replace("%", " por ciento").replace("€", " euros").replace("&", " y ");
        t = cambiar(t, "\\b([01]?\\d|2[0-3]):([0-5]\\d)\\b", m -> {
            int h = Integer.parseInt(m.group(1)), min = Integer.parseInt(m.group(2));
            return letra(h).replaceAll("uno$", "una") + (min == 0 ? " en punto" : " y " + letra(min));
        });
        // Un teléfono o un código se lee cifra a cifra.
        t = cambiar(t, "\\d+", m -> m.group().length() > 6 || (m.group().length() > 1 && m.group().startsWith("0"))
                ? cambiar(m.group(), "\\d", d -> letra(Long.parseLong(d.group())) + " ").trim() : letra(Long.parseLong(m.group())));
        return t.replaceAll("veintiuno (?=grado|euro)", "veintiún ").replaceAll("\\buno (?=grado|euro)", "un ").replaceAll("\\s+", " ").trim();
    }

    /** Solo para probar.py: escribe el resultado de cada argumento. */
    public static void main(String[] a) { for (String t : a) System.out.println(conLetras(t)); }
}
