package es.udit.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Como SesionCliente no usa red, se prueba con una simple lista como "cliente". */
class SesionClienteTest {

    private static final String UNIRSE =
            "{\"evento\":\"UNIRSE\",\"conversacionId\":\"con-general\",\"usuarioId\":\"ana\"}";
    private static final String ENVIAR =
            "{\"evento\":\"ENVIAR\",\"conversacionId\":\"con-general\",\"texto\":\"Hola\"}";

    @Test
    void quienSeUneYEnviaRecibeSuMensajeConEmisorPuestoPorElServidor() {
        List<String> bandeja = new ArrayList<>();
        SesionCliente ana = new SesionCliente(new GestorConversaciones(), bandeja::add);

        ana.procesar(UNIRSE);
        ana.procesar(ENVIAR);

        assertTrue(bandeja.stream().anyMatch(json ->
                json.contains("\"evento\":\"MENSAJE\"")
                        && json.contains("\"emisorId\":\"ana\"")));
    }

    @Test
    void alUnirseRecibeLosMensajesAnterioresDeLaConversacion() {
        GestorConversaciones gestor = new GestorConversaciones();
        List<String> bandejaAna = new ArrayList<>();
        SesionCliente ana = new SesionCliente(gestor, bandejaAna::add);
        ana.procesar(UNIRSE);
        ana.procesar(ENVIAR);

        List<String> bandejaLuis = new ArrayList<>();
        SesionCliente luis = new SesionCliente(gestor, bandejaLuis::add);
        luis.procesar(
                "{\"evento\":\"UNIRSE\",\"conversacionId\":\"con-general\",\"usuarioId\":\"luis\"}");

        assertTrue(bandejaLuis.stream().anyMatch(json ->
                json.contains("\"evento\":\"MENSAJE\"")
                        && json.contains("\"emisorId\":\"ana\"")
                        && json.contains("\"texto\":\"Hola\"")));
    }

    @Test
    void abrirPrivadoUneAmbosUsuariosYReparteSusMensajes() {
        GestorConversaciones gestor = new GestorConversaciones();
        List<String> bandejaAna = new ArrayList<>();
        List<String> bandejaLuis = new ArrayList<>();
        SesionCliente ana = new SesionCliente(gestor, bandejaAna::add);
        SesionCliente luis = new SesionCliente(gestor, bandejaLuis::add);
        ana.procesar(UNIRSE);
        luis.procesar(
                "{\"evento\":\"UNIRSE\",\"conversacionId\":\"con-general\",\"usuarioId\":\"luis\"}");

        String conversacionId = GestorConversaciones.idConversacionPrivada("ana", "luis");
        assertEquals(conversacionId,
                GestorConversaciones.idConversacionPrivada("luis", "ana"));
        ana.procesar("{\"evento\":\"ABRIR_PRIVADO\",\"destinatarioId\":\"luis\"}");

        assertTrue(bandejaAna.stream().anyMatch(json ->
                json.contains("\"evento\":\"USUARIOS\"")
                        && json.contains("\"usuarios\":[\"ana\",\"luis\"]")));
        assertTrue(bandejaAna.stream().anyMatch(json ->
                json.contains("\"evento\":\"PRIVADO\"")
                        && json.contains(conversacionId)
                        && json.contains("\"otroUsuarioId\":\"luis\"")));
        assertTrue(bandejaLuis.stream().anyMatch(json ->
                json.contains("\"evento\":\"PRIVADO\"")
                        && json.contains(conversacionId)
                        && json.contains("\"otroUsuarioId\":\"ana\"")));

        ana.procesar("{\"evento\":\"ENVIAR\",\"conversacionId\":\""
                + conversacionId + "\",\"texto\":\"En privado\"}");

        assertTrue(bandejaLuis.stream().anyMatch(json ->
                json.contains("\"evento\":\"MENSAJE\"")
                        && json.contains("\"texto\":\"En privado\"")));

        gestor.salirDeTodas(luis);
        assertTrue(bandejaAna.stream().anyMatch(json ->
                json.contains("\"evento\":\"USUARIOS\"")
                        && json.contains("\"usuarios\":[\"ana\"]")));
    }

    @Test
    void abrirPrivadoConUsuarioDesconectadoDevuelveError() {
        GestorConversaciones gestor = new GestorConversaciones();
        List<String> bandejaAna = new ArrayList<>();
        SesionCliente ana = new SesionCliente(gestor, bandejaAna::add);
        ana.procesar(UNIRSE);

        ana.procesar("{\"evento\":\"ABRIR_PRIVADO\",\"destinatarioId\":\"luis\"}");

        assertTrue(bandejaAna.stream().anyMatch(json ->
                json.contains("\"codigo\":\"DESTINATARIO_NO_CONECTADO\"")));
    }

    @Test
    void enviarSinHaberseUnidoDaNoParticipante() {
        List<String> bandeja = new ArrayList<>();
        SesionCliente ana = new SesionCliente(new GestorConversaciones(), bandeja::add);

        ana.procesar(ENVIAR);

        assertEquals(1, bandeja.size());
        assertTrue(bandeja.get(0).contains("NO_PARTICIPANTE"));
    }

    @Test
    void unEventoDesconocidoDaFormatoInvalido() {
        List<String> bandeja = new ArrayList<>();
        SesionCliente ana = new SesionCliente(new GestorConversaciones(), bandeja::add);

        ana.procesar("{\"evento\":\"VOLAR\"}");

        assertTrue(bandeja.get(0).contains("FORMATO_INVALIDO"));
    }

    @Test
    void siMongoFallaNoReparteElMensajeYDevuelveErrorInterno() {
        RepositorioMensajes repositorio = new RepositorioMensajes() {
            @Override
            public void guardar(Mensaje mensaje) {
                throw new IllegalStateException("fallo de prueba");
            }

            @Override
            public List<Mensaje> ultimos(String conversacionId, int limite) {
                return List.of();
            }
        };
        GestorConversaciones gestor = new GestorConversaciones(repositorio);
        List<String> bandejaAna = new ArrayList<>();
        List<String> bandejaLuis = new ArrayList<>();
        SesionCliente ana = new SesionCliente(gestor, bandejaAna::add);
        gestor.unir("con-general", bandejaLuis::add);

        ana.procesar(UNIRSE);
        ana.procesar(ENVIAR);

        assertTrue(bandejaAna.stream().anyMatch(json ->
                json.contains("\"codigo\":\"ERROR_INTERNO\"")));
        assertFalse(bandejaAna.stream().anyMatch(json ->
                json.contains("\"evento\":\"MENSAJE\"")));
        assertTrue(bandejaLuis.isEmpty());
    }
}