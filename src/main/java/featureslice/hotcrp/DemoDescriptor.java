package featureslice.hotcrp;

import java.util.List;

/**
 * A bundled demonstration feature ({@code demos/<name>/demo.json}).
 *
 * @param name             demo name
 * @param description      natural-language feature description
 * @param driver           PHP driver script in the demo directory
 * @param upstreamTestGlob HotCRP {@code Unit_Tester} methods that exercise the feature
 * @param primaryClass     main class implementing the feature
 * @param primaryFile      file defining {@code primaryClass}, relative to the checkout
 * @param cases            input case names ({@code cases/<name>.json})
 */
public record DemoDescriptor(String name, String description, String driver, String upstreamTestGlob,
                             String primaryClass, String primaryFile, List<String> cases) {
    public DemoDescriptor {
        cases = List.copyOf(cases == null ? List.of() : cases);
    }
}
