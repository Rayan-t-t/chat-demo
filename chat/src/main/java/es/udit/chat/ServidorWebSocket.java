package es.udit.chat;

import java.net.InetSocketAddress;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;
import io.github.cdimascio.dotenv.Dotenv;

/**
 * Transporte WebSocket. Reutiliza SIN CAMBIOS Protocolo, SesionCliente y
 * GestorConversaciones: solo cambia cómo llegan y salen los mensajes.
 *
 * Diferencia con TCP: aquí NO creamos un hilo por cliente. La librería
 * mantiene un grupo de hilos y llama a onMessage cuando llega algo.
 */
public class ServidorWebSocket extends WebSocketServer {

    // UN solo gestor compartido por todos los clientes WebSocket.
    private final GestorConversaciones gestor;

    public ServidorWebSocket(int puerto, RepositorioMensajes repositorio) {
        super(new InetSocketAddress(puerto));
        this.gestor = new GestorConversaciones(repositorio);
    }

    // Para cada conexión WebSocket, su sesión. Mapa concurrente: lo usan varios hilos.
    private final Map<WebSocket, SesionCliente> sesiones = new ConcurrentHashMap<>();

    /** Un cliente nuevo se conecta: le creamos su sesión. */
    @Override
    public void onOpen(WebSocket conexion, ClientHandshake handshake) {
        // "conexion::send" = "para escribirle a este cliente, usa send de su WebSocket"
        sesiones.put(conexion, new SesionCliente(gestor, conexion::send));
        System.out.println("Cliente conectado: " + conexion.getRemoteSocketAddress());
    }

    /** Llega un mensaje: lo procesa la sesión de ese cliente. */
    @Override
    public void onMessage(WebSocket conexion, String mensaje) {
        SesionCliente sesion = sesiones.get(conexion);
        if (sesion != null) {
            sesion.procesar(mensaje);
        }
    }

    /** El cliente se desconecta: limpiamos, igual que el finally del TCP. */
    @Override
    public void onClose(WebSocket conexion, int codigo, String motivo, boolean remoto) {
        SesionCliente sesion = sesiones.remove(conexion);
        if (sesion != null) {
            gestor.salirDeTodas(sesion);
        }
        System.out.println("Cliente desconectado");
    }

    @Override
    public void onError(WebSocket conexion, Exception e) {
        System.err.println("Error en WebSocket: " + e.getMessage());
    }

    @Override
    public void onStart() {
        System.out.println("Servidor WebSocket escuchando en el puerto " + getPort());
    }

    private static String tiposDeCausa(Throwable error) {
        StringBuilder tipos = new StringBuilder();
        for (Throwable causa = error.getCause(); causa != null; causa = causa.getCause()) {
            if (tipos.length() > 0) {
                tipos.append(" -> ");
            }
            tipos.append(causa.getClass().getSimpleName());
        }
        for (Throwable suprimida : error.getSuppressed()) {
            if (tipos.length() > 0) {
                tipos.append(", ");
            }
            tipos.append("suprimida: ").append(suprimida.getClass().getSimpleName());
        }
        return tipos.length() == 0 ? "ninguna informada" : tipos.toString();
    }

    private static String detalleSeguro(Throwable error, String uri) {
        String detalle = error.getMessage();
        if (detalle == null) {
            return "sin detalle";
        }
        if (uri != null && !uri.isBlank()) {
            detalle = detalle.replace(uri, "[URI oculta]");
        }
        return detalle.replaceAll("mongodb(?:\\+srv)?://[^\\s,}]+", "[URI oculta]");
    }

    public static void main(String[] args) {
        // En este proyecto el fichero local .env está dentro de src/.
        Dotenv dotenv = Dotenv.configure().directory("src").ignoreIfMissing().load();

        String puertoEntorno = System.getenv("PORT");
        if (puertoEntorno == null || puertoEntorno.isBlank()) {
            puertoEntorno = dotenv.get("PORT");
        }
        int puerto = puertoEntorno != null ? Integer.parseInt(puertoEntorno) : 8080;

        String uri = System.getenv("MONGODB_URI");
        if (uri == null || uri.isBlank()) {
            uri = dotenv.get("MONGODB_URI");
        }
        if (uri == null || uri.isBlank()) {
            System.err.println("Falta MONGODB_URI. Defínela en src/.env o como variable de entorno.");
            System.exit(1);
            return;
        }

        RepositorioMensajes repositorio;
        try {
            repositorio = new MongoRepositorioMensajes(uri, "udit_chat");
            System.out.println("Conectado a MongoDB (base de datos udit_chat)");
        } catch (RuntimeException e) {
            // Mostramos solo tipos de excepción para no exponer la cadena de conexión.
            System.err.println("No se pudo conectar a MongoDB (" + e.getClass().getSimpleName()
                    + "; causas: " + tiposDeCausa(e) + "; detalle: "
                    + detalleSeguro(e, uri) + ").");
            System.exit(1);
            return;
        }
        new ServidorWebSocket(puerto, repositorio).start();
    }
}