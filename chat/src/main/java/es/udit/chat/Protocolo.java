package es.udit.chat;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.util.List;

/**
 * Traduce entre el texto JSON que viaja por la red y los objetos Java.
 * No sabe nada de sockets ni de hilos: solo del formato de los mensajes.
 * Todos sus métodos son estáticos porque no guarda estado (es una "caja de herramientas").
 */
public final class Protocolo {

    // --- Nombres de los eventos (el campo "evento" del JSON) ---
    public static final String UNIRSE = "UNIRSE";
    public static final String ENVIAR = "ENVIAR";
    public static final String MENSAJE = "MENSAJE";
    public static final String ERROR = "ERROR";
    public static final String ABRIR_PRIVADO = "ABRIR_PRIVADO";
    public static final String USUARIOS = "USUARIOS";
    public static final String PRIVADO = "PRIVADO";

    // --- Códigos de error (los mismos que en docs/diseno-chat.md, apartado 4.4) ---
    public static final String FORMATO_INVALIDO = "FORMATO_INVALIDO";
    public static final String MENSAJE_INVALIDO = "MENSAJE_INVALIDO";
    public static final String ERROR_INTERNO = "ERROR_INTERNO";
    //**** Añade esta constante debajo de MENSAJE_INVALIDO: ****
    public static final String NO_PARTICIPANTE = "NO_PARTICIPANTE";
    public static final String DESTINATARIO_INVALIDO = "DESTINATARIO_INVALIDO";
    public static final String DESTINATARIO_NO_CONECTADO = "DESTINATARIO_NO_CONECTADO";

    /** Longitud máxima del texto de un mensaje, según el diseño. */
    public static final int MAX_TEXTO = 1000;

    // Un solo Gson para toda la clase: es seguro compartirlo entre hilos.
    // Por defecto escribe el JSON en UNA línea, justo lo que necesitamos.
    private static final Gson GSON = new Gson();

    private Protocolo() {
        // Constructor privado: no tiene sentido crear objetos de esta clase.
    }

    // ------------------------------------------------------------------
    // Eventos que ENVÍA EL CLIENTE. Cada record es un tipo de mensaje.
    // Gson rellena los campos que coinciden por nombre e ignora los demás
    // (por eso no hace falta declarar el campo "evento").
    // ------------------------------------------------------------------

    public record Unirse(String conversacionId, String usuarioId) { }

    public record Enviar(String conversacionId, String texto) { }

    public record AbrirPrivado(String destinatarioId) { }

    // ------------------------------------------------------------------
    // LEER: de texto JSON a objetos Java
    // ------------------------------------------------------------------

    /**
     * Mira solo el "sobre": devuelve el valor del campo "evento".
     * El servidor llama primero a este método para saber qué hacer después.
     */
    public static String leerEvento(String json) throws ProtocoloException {
        if (json == null || json.isBlank()) {
            throw new ProtocoloException(FORMATO_INVALIDO, "Mensaje vacío");
        }
        try {
            JsonElement raiz = JsonParser.parseString(json);
            if (!raiz.isJsonObject()) {
                throw new ProtocoloException(FORMATO_INVALIDO, "El mensaje no es un objeto JSON");
            }
            JsonElement evento = raiz.getAsJsonObject().get("evento");
            if (evento == null || !evento.isJsonPrimitive()) {
                throw new ProtocoloException(FORMATO_INVALIDO, "Falta el campo evento");
            }
            return evento.getAsString();
        } catch (JsonParseException e) {
            // Gson lanza esta excepción cuando el texto no es JSON válido.
            throw new ProtocoloException(FORMATO_INVALIDO, "JSON mal formado");
        }
    }

    /** Convierte el JSON de un evento UNIRSE y comprueba que trae sus datos. */
    public static Unirse leerUnirse(String json) throws ProtocoloException {
        Unirse unirse = convertir(json, Unirse.class);
        if (estaVacio(unirse.conversacionId()) || estaVacio(unirse.usuarioId())) {
            throw new ProtocoloException(FORMATO_INVALIDO, "Faltan conversacionId o usuarioId");
        }
        return unirse;
    }

    /** Convierte el JSON de un evento ENVIAR y valida el texto (1 a 1000 caracteres). */
    public static Enviar leerEnviar(String json) throws ProtocoloException {
        Enviar enviar = convertir(json, Enviar.class);
        if (estaVacio(enviar.conversacionId())) {
            throw new ProtocoloException(FORMATO_INVALIDO, "Falta conversacionId");
        }
        // Validamos AQUÍ, en la entrada: nada inválido llega al resto del servidor.
        if (estaVacio(enviar.texto()) || enviar.texto().length() > MAX_TEXTO) {
            throw new ProtocoloException(MENSAJE_INVALIDO,
                    "El texto debe tener entre 1 y " + MAX_TEXTO + " caracteres");
        }
        return enviar;
    }

    /** Lee una solicitud para abrir una conversación con otro usuario conectado. */
    public static AbrirPrivado leerAbrirPrivado(String json) throws ProtocoloException {
        AbrirPrivado solicitud = convertir(json, AbrirPrivado.class);
        if (estaVacio(solicitud.destinatarioId())) {
            throw new ProtocoloException(FORMATO_INVALIDO, "Falta destinatarioId");
        }
        return solicitud;
    }

    // ------------------------------------------------------------------
    // ESCRIBIR: de objetos Java a texto JSON (lo que ENVÍA EL SERVIDOR)
    // ------------------------------------------------------------------

    /** Construye {"evento":"MENSAJE","mensaje":{...}} listo para enviar. */
    public static String mensajeJson(Mensaje mensaje) {
        JsonObject objeto = new JsonObject();
        objeto.addProperty("evento", MENSAJE);
        objeto.add("mensaje", GSON.toJsonTree(mensaje)); // el Mensaje anidado
        return GSON.toJson(objeto);
    }

    /** Anuncia los usuarios conectados a los clientes activos. */
    public static String usuariosJson(List<String> usuarios) {
        JsonObject objeto = new JsonObject();
        objeto.addProperty("evento", USUARIOS);
        objeto.add("usuarios", GSON.toJsonTree(usuarios));
        return GSON.toJson(objeto);
    }

    /** Indica a ambos participantes qué conversación privada se ha abierto. */
    public static String privadoJson(String conversacionId, String otroUsuarioId) {
        JsonObject objeto = new JsonObject();
        objeto.addProperty("evento", PRIVADO);
        objeto.addProperty("conversacionId", conversacionId);
        objeto.addProperty("otroUsuarioId", otroUsuarioId);
        return GSON.toJson(objeto);
    }

    /** Construye {"evento":"ERROR","codigo":"...","mensaje":"..."} listo para enviar. */
    public static String errorJson(String codigo, String mensaje) {
        JsonObject objeto = new JsonObject();
        objeto.addProperty("evento", ERROR);
        objeto.addProperty("codigo", codigo);
        objeto.addProperty("mensaje", mensaje);
        return GSON.toJson(objeto);
    }

    // ------------------------------------------------------------------
    // Métodos auxiliares (privados: solo los usa esta clase)
    // ------------------------------------------------------------------

    /** Convierte JSON en un objeto de la clase indicada, o lanza ProtocoloException. */
    private static <T> T convertir(String json, Class<T> clase) throws ProtocoloException {
        try {
            T objeto = GSON.fromJson(json, clase);
            if (objeto == null) { // Gson devuelve null si el texto está vacío
                throw new ProtocoloException(FORMATO_INVALIDO, "Mensaje vacío");
            }
            return objeto;
        } catch (JsonParseException e) {
            throw new ProtocoloException(FORMATO_INVALIDO, "JSON mal formado");
        }
    }

    private static boolean estaVacio(String texto) {
        return texto == null || texto.isBlank();
    }
}