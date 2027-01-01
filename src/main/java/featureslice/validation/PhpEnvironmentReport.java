package featureslice.validation;

import java.util.List;

/**
 * Result of checking a PHP installation against a target's requirements.
 *
 * @param executable          php command used
 * @param version             reported PHP_VERSION, or null if php could not be run
 * @param minVersion          minimum version the target requires
 * @param versionSupported    version ≥ minVersion
 * @param testedByTarget      the version's major.minor appears in the target's CI matrix
 * @param loadedIniFile       php.ini in use, if any
 * @param missingExtensions   required extensions that are not loaded
 * @param error               why php could not be run, if it could not
 */
public record PhpEnvironmentReport(
        String executable,
        String version,
        String minVersion,
        boolean versionSupported,
        boolean testedByTarget,
        String loadedIniFile,
        List<String> missingExtensions,
        String error) {

    public PhpEnvironmentReport {
        missingExtensions = List.copyOf(missingExtensions);
    }

    /** Usable for running the target: php runs, is new enough, and has every required extension. */
    public boolean ok() {
        return error == null && versionSupported && missingExtensions.isEmpty();
    }
}
