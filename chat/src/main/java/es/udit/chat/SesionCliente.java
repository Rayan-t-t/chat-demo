package es.udit.chat;

import java.util.function.Consumer;

/**
 * Representa a UN cliente conectado, sea cual sea el transporte (TCP o
 * WebSocket). Contiene la lógica del chat: qué hacer con cada evento.
 * NO sabe nada de sockets: para hablar con el cliente usa una función
 * "envio" que le da quien la crea.
 *
 * Implementa CanalCliente porque es lo que el gestor guarda en la lista
 * de unidos a cada conversación.
 */
public class SesionCliente implements CanalCliente {

    private final GestorConversaciones gestor;
    private final Consumer<String> envio; // "cómo escribirle a este cliente"

    // volatile: varios hilos pueden leer este valor, y así todos ven el último.
    private volatile String usuarioId = "anonimo";

    public SesionCliente(GestorConversaciones gestor, Consumer<String> envio) {
        this.gestor = gestor;
        this.envio = envio;
    }

    /** Procesa una línea que llegó del cliente. Es lo que antes hacía ManejadorConexion. */
    public void procesar(String linea) {
        try {
            String evento = Protocolo.leerEvento(linea);
            switch (evento) {
                case Protocolo.UNIRSE -> manejarUnirse(linea);
                case Protocolo.ENVIAR -> manejarEnviar(linea);
                case Protocolo.ABRIR_PRIVADO -> manejarAbrirPrivado(linea);
                default -> throw new ProtocoloException(
                        Protocolo.FORMATO_INVALIDO, "Evento desconocido: " + evento);
            }
        } catch (ProtocoloException e) {
            // Si el mensaje es inválido, se lo decimos SOLO a quien lo envió.
            enviar(Protocolo.errorJson(e.getCodigo(), e.getMessage()));
        }
    }

    private void manejarUnirse(String linea) throws ProtocoloException {
        Protocolo.Unirse unirse = Protocolo.leerUnirse(linea);
        usuarioId = unirse.usuarioId();
        gestor.registrarUsuario(usuarioId, this);
        gestor.unir(unirse.conversacionId(), this);
        System.out.println(usuarioId + " se unió a " + unirse.conversacionId());
        for (Mensaje mensaje : gestor.historial(unirse.conversacionId())) {
            enviar(Protocolo.mensajeJson(mensaje));
        }
    }

    private void manejarAbrirPrivado(String linea) throws ProtocoloException {
        Protocolo.AbrirPrivado solicitud = Protocolo.leerAbrirPrivado(linea);
        String destinatarioId = solicitud.destinatarioId();
        if (destinatarioId.equals(usuarioId)) {
            throw new ProtocoloException(
                    Protocolo.DESTINATARIO_INVALIDO, "No puedes abrir un chat contigo mismo");
        }

        var participantes = gestor.canalesDeUsuario(usuarioId);
        if (!participantes.contains(this)) {
            throw new ProtocoloException(
                    Protocolo.NO_PARTICIPANTE, "Debes unirte al chat antes de abrir un privado");
        }
        var destinatarios = gestor.canalesDeUsuario(destinatarioId);
        if (destinatarios.isEmpty()) {
            throw new ProtocoloException(
                    Protocolo.DESTINATARIO_NO_CONECTADO, "Ese usuario ya no está conectado");
        }

        String conversacionId =
                GestorConversaciones.idConversacionPrivada(usuarioId, destinatarioId);
        for (CanalCliente participante : participantes) {
            gestor.unir(conversacionId, participante);
            participante.enviar(Protocolo.privadoJson(conversacionId, destinatarioId));
        }
        for (CanalCliente destinatario : destinatarios) {
            gestor.unir(conversacionId, destinatario);
            destinatario.enviar(Protocolo.privadoJson(conversacionId, usuarioId));
        }

        for (Mensaje mensaje : gestor.historial(conversacionId)) {
            for (CanalCliente participante : participantes) {
                participante.enviar(Protocolo.mensajeJson(mensaje));
            }
            for (CanalCliente destinatario : destinatarios) {
                destinatario.enviar(Protocolo.mensajeJson(mensaje));
            }
        }
    }

    private void manejarEnviar(String linea) throws ProtocoloException {
        Protocolo.Enviar enviar = Protocolo.leerEnviar(linea);
        if (!gestor.estaUnido(enviar.conversacionId(), this)) {
            throw new ProtocoloException(Protocolo.NO_PARTICIPANTE,
                    "No perteneces a la conversación " + enviar.conversacionId());
        }
        // El emisor lo pone el SERVIDOR (quien se unió), no el cliente.
        try {
            gestor.publicar(enviar.conversacionId(), usuarioId, enviar.texto());
        } catch (PersistenciaException e) {
            System.err.println("No se pudo guardar el mensaje ("
                    + e.getCause().getClass().getSimpleName() + ")");
            enviar(Protocolo.errorJson(
                    Protocolo.ERROR_INTERNO,
                    "No se pudo guardar el mensaje. Inténtalo de nuevo."));
        }
    }

    /**
     * Envía un mensaje a este cliente. "synchronized" porque varios hilos
     * pueden llamarlo a la vez al repartir mensajes, y no queremos que dos
     * escrituras se mezclen en la misma conexión.
     */
    @Override
    public synchronized void enviar(String json) {
        envio.accept(json);
    }
}