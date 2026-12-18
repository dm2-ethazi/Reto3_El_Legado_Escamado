package es.legadoescamado.anuario.characters;

import es.legadoescamado.anuario.characters.CharacterProfile.Ubicacion;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

/** Define cómo consultar y modificar la ubicación de una ficha a partir de su estado anterior. */
public interface LocationRepository {
    CompletionStage<Optional<Ubicacion>> findLocation(UUID id);
    CompletionStage<Ubicacion> saveLocation(UUID id, Ubicacion expected, Ubicacion value);
    CompletionStage<Void> deleteLocation(UUID id, Ubicacion expected);

    default CompletionStage<Optional<CharacterProfile>> findLocationProfile(CharacterProfile member) {
        return findLocation(member.id()).thenApply(place -> Optional.of(member.withLocation(place.orElse(null))));
    }

    default CompletionStage<CharacterProfile> changeLocation(CharacterProfile member, Ubicacion expected, Ubicacion value) {
        if (value == null) return deleteLocation(member.id(), expected).thenApply(ignored -> member.withLocation(null));
        return saveLocation(member.id(), expected, value).thenApply(member::withLocation);
    }
}
