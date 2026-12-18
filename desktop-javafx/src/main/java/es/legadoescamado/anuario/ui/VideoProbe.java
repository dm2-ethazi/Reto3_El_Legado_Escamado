package es.legadoescamado.anuario.ui;

import static es.legadoescamado.anuario.config.Texts.tr;

import es.legadoescamado.anuario.characters.LocalMediaFiles;
import javafx.animation.PauseTransition;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.util.Duration;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/** Comprueba que JavaFX pueda abrir el MP4 y devuelve su duración en milisegundos. */
final class VideoProbe {
    static CompletableFuture<Long> duration(Path path) {
        var result = new CompletableFuture<Long>();
        try {
            long containerDuration = LocalMediaFiles.videoDuration(path);
            if (containerDuration > 60_000) {
                throw new IllegalArgumentException(tr("el_video_supera_los_60_segundos"));
            }
            // Tras leer la duración del contenedor, comprueba que el reproductor reconoce una pista de vídeo.
            var media = new Media(path.toUri().toString());
            var player = new MediaPlayer(media);
            var timeout = new PauseTransition(Duration.seconds(12));
            Runnable invalid = () -> result.completeExceptionally(
                    new IllegalArgumentException(tr("no_se_pudo_leer_un_video_mp4")));
            media.setOnError(invalid);
            player.setOnError(invalid);
            timeout.setOnFinished(event -> invalid.run());
            player.setOnReady(() -> {
                var elapsed = media.getDuration();
                if (media.getWidth() <= 0 || !Double.isFinite(elapsed.toMillis()) || elapsed.toMillis() <= 0) invalid.run();
                else if (elapsed.greaterThan(Duration.seconds(60))) result.completeExceptionally(
                        new IllegalArgumentException(tr("el_video_supera_los_60_segundos")));
                else result.complete(Math.max(1, Math.round(elapsed.toMillis())));
            });
            result.whenComplete((duration, failure) -> {
                timeout.stop();
                player.dispose();
            });
            timeout.play();
            if (player.getError() != null || media.getError() != null) invalid.run();
        } catch (IllegalArgumentException error) {
            result.completeExceptionally(error);
        } catch (java.io.IOException error) {
            String message = error.getMessage();
            result.completeExceptionally(new IllegalArgumentException(
                    message == null || message.isBlank() ? tr("selecciona_un_video_mp4_compatible") : message));
        } catch (RuntimeException error) {
            result.completeExceptionally(new IllegalArgumentException(tr("no_se_pudo_leer_un_video_mp4")));
        }
        return result;
    }

    private VideoProbe() {}
}
