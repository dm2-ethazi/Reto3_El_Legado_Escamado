package es.legadoescamado.anuario.characters;

import es.legadoescamado.anuario.characters.CharacterProfile.Magia;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

/** Gestiona el documento de magia asociado al identificador de cada estudiante. */
public interface MagicRepository {
    default CompletionStage<Boolean> supportsMagic() {
        return java.util.concurrent.CompletableFuture.completedFuture(true);
    }

    default boolean requiresCompleteDocument() { return false; }

    CompletionStage<Optional<Magia>> findMagic(UUID id);
    CompletionStage<Magia> createMagic(UUID id);
    default CompletionStage<Magia> createMagic(UUID id, Magia draft) { return createMagic(id); }
    CompletionStage<Magia> updateMagic(UUID id, Magia original, Magia edited);
    CompletionStage<Void> deleteMagic(UUID id, Magia original);

    enum Failure { STUDENT_MISSING, CONFLICT, UNAVAILABLE }

    final class MagicException extends RuntimeException {
        private final Failure reason;

        public MagicException(Failure reason) {
            super(reason.name());
            this.reason = reason;
        }

        public Failure reason() { return reason; }
    }
}
