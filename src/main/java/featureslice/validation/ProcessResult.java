package featureslice.validation;

import java.time.Duration;
import java.util.List;

/** Outcome of one external process run. */
public record ProcessResult(List<String> command, int exitCode, String stdout, String stderr,
                            Duration elapsed, boolean timedOut) {

    public ProcessResult {
        command = List.copyOf(command);
    }

    public boolean succeeded() {
        return !timedOut && exitCode == 0;
    }
}
