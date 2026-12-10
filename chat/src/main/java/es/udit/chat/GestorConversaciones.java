package es.udit.chat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Guarda quién está en cada conversación y reparte los mensajes.
 *
 * ES UN OBJETO COMPARTIDO: lo usan a la vez todos los hilos del servidor
 * (uno por cliente). Por eso usa estructuras seguras para varios hilos.
 */
public class GestorConversaciones {

    /** Cuántos mensajes recibe un cliente al entrar en una conversación. */
    private static final int HISTORIAL_MAXIMO = 50;

    // conversacionId -> conjunto de clientes unidos a ella.
    // ConcurrentHashMap permite que varios hilos lean y modifiquen el mapa
    // a la vez sin corromperlo (con un HashMap normal NO sería seguro).
    private final Map<String, Set<CanalCliente>> conversaciones = new ConcurrentHashMap<>();

    // Canal -> nombre de usuario. Solo se registran clientes que ya enviaron UNIRSE.
    private final Map<CanalCliente, String> usuarios = new ConcurrentHashMap<>();

    // Dónde se guardan los mensajes (memoria o MongoDB): el gestor no lo sabe.
    private final RepositorioMensajes repositorio;

    /** Sin argumentos: guarda en memoria. Lo usan las pruebas y el servidor TCP. */
    public GestorConversaciones() {
        this(new MemoriaRepositorioMensajes());
    }

    public GestorConversaciones(RepositorioMensajes repositorio) {
        this.repositorio = repositorio;
    }

    /** Añade un cliente a una conversación (la crea si no existía). */
    public void unir(String conversacionId, CanalCliente canal) {
        conversaciones
                // computeIfAbsent es atómico: si dos hilos crean la misma
                // conversación a la vez, solo se crea un conjunto.
                .computeIfAbsent(conversacionId, id -> ConcurrentHashMap.newKeySet())
                .add(canal);
    }

    /** Registra un cliente conectado y anuncia la lista actualizada. */
    public void registrarUsuario(String usuarioId, CanalCliente canal) {
        usuarios.put(canal, usuarioId);
        difundirUsuarios();
    }

    /** Devuelve los nombres de usuario conectados, sin repetirlos. */
    public List<String> usuariosConectados() {
        return usuarios.values().stream().distinct().sorted().toList();
    }

    /** Devuelve las conexiones activas que pertenecen a un usuario. */
    public List<CanalCliente> canalesDeUsuario(String usuarioId) {
        return usuarios.entrySet().stream()
                .filter(entrada -> entrada.getValue().equals(usuarioId))
                .map(Map.Entry::getKey)
                .toList();
    }

    /** Genera el mismo identificador privado independientemente del orden de los nombres. */
    public static String idConversacionPrivada(String primerUsuario, String segundoUsuario) {
        String primero = primerUsuario.compareTo(segundoUsuario) <= 0
                ? primerUsuario : segundoUsuario;
        String segundo = primerUsuario.compareTo(segundoUsuario) <= 0
                ? segundoUsuario : primerUsuario;
        return "privada-"
                + codificarId(primero) + "-"
                + codificarId(segundo);
    }

    private static String codificarId(String usuarioId) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(usuarioId.getBytes(StandardCharsets.UTF_8));
    }

    private void difundirUsuarios() {
        String json = Protocolo.usuariosJson(usuariosConectados());
        for (CanalCliente canal : usuarios.keySet()) {
            try {
                canal.enviar(json);
            } catch (RuntimeException e) {
                System.err.println("No se pudo actualizar la lista de usuarios a un cliente.");
            }
        }
    }

    /** Saca a un cliente de una conversación. */
    public void salir(String conversacionId, CanalCliente canal) {
        Set<CanalCliente> unidos = conversaciones.get(conversacionId);
        if (unidos != null) {
            unidos.remove(canal);
        }
    }

    /** Saca a un cliente de TODAS las conversaciones (cuando se desconecta). */
    public void salirDeTodas(CanalCliente canal) {
        for (Set<CanalCliente> unidos : conversaciones.values()) {
            unidos.remove(canal);
        }
        if (usuarios.remove(canal) != null) {
            difundirUsuarios();
        }
    }

    /** ¿Está este cliente en la conversación? Sirve para el error NO_PARTICIPANTE. */
    public boolean estaUnido(String conversacionId, CanalCliente canal) {
        Set<CanalCliente> unidos = conversaciones.get(conversacionId);
        return unidos != null && unidos.contains(canal);
    }

    /**
     * Crea el mensaje, lo guarda y lo reparte a todos los unidos.
     * El SERVIDOR pone el id y la fecha, no el cliente.
     *
     * ID CON UUID: antes usábamos un contador (msg-000001...). Con mensajes
     * guardados en una base de datos, el contador vuelve a 1 al reiniciar el
     * servidor y repetiría ids que ya existen. Un UUID es único sin
     * necesidad de coordinar nada.
     *
     * LIMITACIÓN CONOCIDA (retos para clase): guardar en Mongo bloquea el hilo
     * de quien envía mientras tarda; y si dos hilos publican a la vez, dos
     * clientes podrían recibir los mensajes en distinto orden.
     */
    public Mensaje publicar(String conversacionId, String emisorId, String texto) {
        Mensaje mensaje = new Mensaje(
                "msg-" + UUID.randomUUID(),
                conversacionId,
                emisorId,
                texto,
                Instant.now().toString());

        // Guardamos antes de repartir: no confirmamos mensajes que no quedaron persistidos.
        try {
            repositorio.guardar(mensaje);
        } catch (RuntimeException e) {
            throw new PersistenciaException("No se pudo guardar el mensaje", e);
        }

        String json = Protocolo.mensajeJson(mensaje);
        Set<CanalCliente> unidos = conversaciones.get(conversacionId);
        if (unidos != null) {
            for (CanalCliente canal : unidos) {
                try {
                    canal.enviar(json);
                } catch (RuntimeException e) {
                    // Si un cliente falla, los demás deben recibirlo igual.
                    System.err.println("No se pudo enviar a un cliente: " + e.getMessage());
                }
            }
        }
        return mensaje;
    }

    /** Los últimos mensajes de una conversación (vacío si la base de datos falla). */
    public List<Mensaje> historial(String conversacionId) {
        try {
            return repositorio.ultimos(conversacionId, HISTORIAL_MAXIMO);
        } catch (RuntimeException e) {
            System.err.println("No se pudo leer el historial: " + e.getMessage());
            return List.of();
        }
    }
}