package es.udit.chat;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import io.github.cdimascio.dotenv.Dotenv;

/**
 * Punto de entrada del servidor TCP. Su trabajo: esperar clientes y
 * entregar cada uno a un ManejadorConexion que corre en su propio hilo.
 */
public class ServidorChat {

    private final int puerto;
    // UN solo gestor, COMPARTIDO por todos los hilos.
    private final GestorConversaciones gestor;

    public ServidorChat(int puerto, RepositorioMensajes repositorio) {
        this.puerto = puerto;
        this.gestor = new GestorConversaciones(repositorio);
    }

    public void iniciar() throws IOException {
        // try-with-resources: el ServerSocket se cierra solo al terminar.
        try (ServerSocket servidor = new ServerSocket(puerto)) {
            System.out.println("Servidor de chat escuchando en el puerto " + puerto);

            while (true) {
                // accept() se BLOQUEA hasta que llega un cliente nuevo.
                Socket socket = servidor.accept();
                try {
                    ManejadorConexion manejador = new ManejadorConexion(socket, gestor);
                    // Un hilo nuevo por cliente: así el servidor vuelve YA a
                    // accept() y puede atender al siguiente.
                    new Thread(manejador, "cliente-" + socket.getPort()).start();
                } catch (IOException e) {
                    System.err.println("No se pudo atender al cliente: " + e.getMessage());
                    socket.close();
                }
            }
        }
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

    public static void main(String[] args) throws IOException {
        int puerto = 8082; // el puerto del chat según docs/acuerdo-tecnico
        if (args.length > 0) {
            puerto = Integer.parseInt(args[0]);
        }

        // En este proyecto el fichero local .env está dentro de src/.
        Dotenv dotenv = Dotenv.configure().directory("src").ignoreIfMissing().load();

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
            // Mostramos detalle seguro para no exponer la cadena de conexión.
            System.err.println("No se pudo conectar a MongoDB (" + e.getClass().getSimpleName()
                    + "; causas: " + tiposDeCausa(e) + "; detalle: "
                    + detalleSeguro(e, uri) + ").");
            System.exit(1);
            return;
        }

        new ServidorChat(puerto, repositorio).iniciar();
    }
}
