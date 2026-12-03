package es.legadoescamado.anuario.characters;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import es.legadoescamado.anuario.api.ApiFailure;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.Map;

import static es.legadoescamado.anuario.characters.SearchText.normalize;

public final class MockCharacterRepository implements CharacterRepository {
    private final ObjectMapper mapper = new ObjectMapper();
    private final Path store;
    private CompletableFuture<Data> profiles;

    public MockCharacterRepository() {
        this(null);
    }

    public MockCharacterRepository(Path store) {
        this.store = store == null ? null : store.toAbsolutePath();
    }

    private Data readProfiles() {
        try (var stream = MockCharacterRepository.class.getResourceAsStream("/demo/personajes.json")) {
            var seed = new ArrayList<CharacterProfile>();
            if (stream != null) seed.addAll(mapper.readValue(stream, new TypeReference<List<CharacterProfile>>() {}));
            try (var staff = getClass().getResourceAsStream("/demo/personal-hogwarts.json")) {
                if (staff != null) seed.addAll(mapper.readValue(staff, new TypeReference<List<CharacterProfile>>() {}));
            }
            var changes = new LinkedHashMap<UUID, CharacterProfile>();
            var deleted = new HashSet<UUID>();
            if (store != null && Files.exists(store)) {
                for (var row : mapper.readValue(store.toFile(), new TypeReference<List<ObjectNode>>() {})) {
                    var marker = row.remove("baja_local");
                    var saved = mapper.treeToValue(row, CharacterProfile.class);
                    changes.put(saved.id(), saved);
                    if (marker != null && marker.asBoolean()) deleted.add(saved.id());
                }
            }
            return new Data(List.copyOf(seed), changes, deleted);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private synchronized CompletableFuture<Data> profiles() {
        if (profiles == null || profiles.isCompletedExceptionally()) {
            profiles = CompletableFuture.supplyAsync(this::readProfiles);
        }
        return profiles;
    }

    @Override
    public CompletionStage<Optional<CharacterProfile>> findById(UUID id) {
        return profiles().thenApplyAsync(data -> snapshot(data).stream()
                .filter(profile -> profile.id().equals(id))
                .filter(MemberEligibility::isEligibleProfile)
                .findFirst());
    }

    @Override
    public CompletionStage<Page> search(Query query) {
        return profiles().thenApplyAsync(data -> {
            String needle = normalize(query.text());
            var filtered = snapshot(data).stream()
                    .filter(MemberEligibility::isEligibleProfile)
                    .filter(profile -> query.house() == null || profile.house() == query.house())
                    .filter(profile -> query.role() == null || query.role() == MemberEligibility.Role.fromLabel(profile.rol()))
                    .filter(profile -> matchesSpecies(query, profile.especie()))
                    .filter(profile -> normalize(profile.nombre()).contains(needle)
                            || profile.alias().stream().anyMatch(alias -> normalize(alias).contains(needle)))
                    .sorted(CharacterRepository.order(query.sort()))
                    .toList();
            int start = (int) Math.min((long) query.page() * query.size(), filtered.size());
            int end = (int) Math.min((long) start + query.size(), filtered.size());
            return new Page(filtered.subList(start, end), filtered.size());
        });
    }

    private static boolean matchesSpecies(Query query, String value) {
        if (!query.hasSpeciesFilter()) return true;
        return switch (query.speciesMatch()) {
            case EXACT -> query.species().equalsIgnoreCase(value);
            case CATALOG -> query.species().equals(SpeciesCatalog.forValue(value).english());
            case UNSPECIFIED -> SpeciesCatalog.forValue(value).equals(SpeciesCatalog.UNSPECIFIED);
        };
    }

    @Override
    public CompletionStage<CharacterProfile> save(CharacterProfile profile) {
        return profiles().thenApplyAsync(data -> saveStudent(data, profile));
    }

    @Override
    public CompletionStage<Void> delete(UUID id) {
        return profiles().thenAcceptAsync(data -> deleteMember(data, id, null));
    }

    @Override
    public CompletionStage<Void> delete(CharacterProfile original) {
        return profiles().thenAcceptAsync(data -> deleteMember(data, original.id(), original));
    }

    @Override
    public CompletionStage<CharacterProfile> update(CharacterProfile original, CharacterProfile edited) {
        return profiles().thenApplyAsync(data -> updateMember(data, original, edited));
    }

    private synchronized CharacterProfile updateMember(Data data, CharacterProfile original, CharacterProfile edited) {
        var current = requireMember(data, original.id());
        if (!original.id().equals(edited.id()) || !current.equals(original)) throw operationError(409);
        return save(data, edited);
    }

    private synchronized void deleteMember(Data data, UUID id, CharacterProfile original) {
        var current = requireMember(data, id);
        if (original != null && !current.equals(original)) throw operationError(409);
        var changes = new LinkedHashMap<>(data.changes());
        var deleted = new HashSet<>(data.deleted());
        changes.put(id, current);
        deleted.add(id);
        if (store != null) write(changes, deleted);
        data.changes().put(id, current);
        data.deleted().add(id);
    }

    private CharacterProfile requireMember(Data data, UUID id) {
        if (id == null) throw new IllegalArgumentException("Falta el UUID del miembro.");
        return snapshot(data).stream().filter(profile -> profile.id().equals(id))
                .filter(MemberEligibility::isEligibleProfile).findFirst()
                .orElseThrow(() -> operationError(404));
    }

    private static ApiFailure.ResponseException operationError(int status) {
        return new ApiFailure.ResponseException(new ApiFailure(status, "", "", ""));
    }

    private synchronized CharacterProfile saveStudent(Data data, CharacterProfile profile) {
        if (data.deleted().contains(profile.id())) throw operationError(404);
        return save(data, profile);
    }

    private synchronized List<CharacterProfile> snapshot(Data data) {
        var merged = new LinkedHashMap<UUID, CharacterProfile>();
        data.seed().forEach(profile -> merged.put(profile.id(), profile));
        merged.putAll(data.changes());
        merged.keySet().removeAll(data.deleted());
        return List.copyOf(merged.values());
    }

    private synchronized CharacterProfile save(Data data, CharacterProfile profile) {
        if (!MemberEligibility.isEligibleProfile(profile)) {
            throw new IllegalArgumentException("El miembro requiere un nombre, una casa y un rol válidos.");
        }
        var changes = new LinkedHashMap<>(data.changes());
        changes.put(profile.id(), profile);
        if (store != null) write(changes, data.deleted());
        data.changes().put(profile.id(), profile);
        return profile;
    }

    private void write(Map<UUID, CharacterProfile> changes, Set<UUID> deleted) {
        try {
            Files.createDirectories(store.getParent());
            Path temporary = Files.createTempFile(store.getParent(), "personajes-", ".json");
            try {
                var rows = mapper.createArrayNode();
                for (var profile : changes.values()) {
                    ObjectNode row = mapper.valueToTree(profile);
                    if (deleted.contains(profile.id())) row.put("baja_local", true);
                    rows.add(row);
                }
                mapper.writerWithDefaultPrettyPrinter().writeValue(temporary.toFile(), rows);
                try {
                    Files.move(temporary, store, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException fallback) {
                    Files.move(temporary, store, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private record Data(List<CharacterProfile> seed, Map<UUID, CharacterProfile> changes, Set<UUID> deleted) {}
}
