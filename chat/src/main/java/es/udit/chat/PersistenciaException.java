package es.udit.chat;

/** Indica que no se pudo guardar un mensaje antes de repartirlo. */
public class PersistenciaException extends RuntimeException {

    public PersistenciaException(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }
}
