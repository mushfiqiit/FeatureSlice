package featureslice.model;

import java.util.List;

/**
 * Describes a target repository pinned to one commit.
 *
 * @param name                  short name, e.g. {@code hotcrp}
 * @param repository            canonical clone URL
 * @param commit                pinned full commit hash
 * @param commitDate            committer date of {@code commit}
 * @param defaultCheckout       checkout location relative to the working directory
 * @param language              implementation language of the target
 * @param minPhpVersion         minimum PHP version the target requires
 * @param testedPhpVersions     PHP minor versions the target's own CI tests
 * @param requiredPhpExtensions PHP extensions the target needs
 * @param bootstrap             target's initialization entry point
 * @param autoloader            target's class autoloader
 * @param demos                 demonstration features bundled for this target
 */
public record TargetDescriptor(
        String name,
        String repository,
        String commit,
        String commitDate,
        String defaultCheckout,
        String language,
        String minPhpVersion,
        List<String> testedPhpVersions,
        List<String> requiredPhpExtensions,
        String bootstrap,
        String autoloader,
        List<String> demos) {

    public TargetDescriptor {
        testedPhpVersions = List.copyOf(testedPhpVersions == null ? List.of() : testedPhpVersions);
        requiredPhpExtensions = List.copyOf(requiredPhpExtensions == null ? List.of() : requiredPhpExtensions);
        demos = List.copyOf(demos == null ? List.of() : demos);
    }
}
