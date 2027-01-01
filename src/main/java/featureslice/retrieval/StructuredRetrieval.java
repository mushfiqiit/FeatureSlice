package featureslice.retrieval;

import com.fasterxml.jackson.databind.JsonNode;
import featureslice.indexing.glean.GleanClient;
import featureslice.indexing.glean.GleanDb;
import featureslice.indexing.glean.GleanSchema;
import featureslice.indexing.glean.QueryResult;

import java.io.IOException;
import java.util.List;

/**
 * Structured retrieval: Angle queries against the Glean {@code fsphp.1} index of one commit.
 * Every method builds an Angle query, runs it through {@link GleanClient}, and returns the facts.
 */
public final class StructuredRetrieval {
    private final GleanClient glean;
    private final GleanDb db;

    public StructuredRetrieval(GleanClient glean, GleanDb db) {
        this.glean = glean;
        this.db = db;
    }

    public GleanDb db() {
        return db;
    }

    private static String p(String predicate) {
        return GleanSchema.predicate(predicate);
    }

    public QueryResult run(String angle) throws IOException {
        return glean.query(db, angle, 0, true);
    }

    public static String indexInfoQuery() {
        return p("IndexInfo") + " _";
    }

    public static String declarationQuery(String qname) {
        return p("Declaration") + " { qname = " + Angle.string(qname) + " }";
    }

    public static String declarationsInFileQuery(String path) {
        return "D where " + p("FileDeclaration") + " { file = " + Angle.string(path) + ", declaration = D }";
    }

    public static String membersQuery(String classQname) {
        return "M where C = " + declarationQuery(classQname) + "; " + p("Member") + " { container = C, member = M }";
    }

    public static String declarationsByNameQuery(String shortName) {
        return "D where " + p("DeclarationName") + " { lowerName = " + Angle.string(shortName.toLowerCase(java.util.Locale.ROOT))
                + ", declaration = D }";
    }

    public static String referencesToQuery(String qname) {
        return "R where D = " + declarationQuery(qname) + "; " + p("ReferenceTarget") + " { target = D, reference = R }";
    }

    public static String callsToQuery(String qname) {
        return "C where D = " + declarationQuery(qname) + "; " + p("ReferenceTarget")
                + " { target = D, reference = R }; C = " + p("Call") + " { reference = R }";
    }

    public static String instantiationsOfQuery(String classQname) {
        return "I where D = " + declarationQuery(classQname) + "; " + p("ReferenceTarget")
                + " { target = D, reference = R }; I = " + p("Instantiation") + " { reference = R }";
    }

    public static String subclassesQuery(String classQname) {
        return "I where P = " + declarationQuery(classQname) + "; " + p("InheritanceTarget")
                + " { parent = P, inheritance = I }";
    }

    public static String includesFromQuery(String path) {
        return p("Include") + " { file = " + Angle.string(path) + " }";
    }

    public static String includersOfQuery(String path) {
        return p("Include") + " { target = { just = " + Angle.string(path) + " } }";
    }

    public static String referencesWithResolutionQuery(String referenceKind, String resolution) {
        return p("Reference") + " { kind = " + referenceKind + ", resolution = " + resolution + " }";
    }

    public JsonNode indexInfo() throws IOException {
        List<JsonNode> f = run(indexInfoQuery()).facts();
        return f.isEmpty() ? null : FactViews.key(f.get(0));
    }

    public List<FactViews.DeclarationView> declaration(String qname) throws IOException {
        return run(declarationQuery(qname)).facts().stream().map(FactViews::declaration).toList();
    }

    public List<FactViews.DeclarationView> declarationsInFile(String path) throws IOException {
        return run(declarationsInFileQuery(path)).facts().stream().map(FactViews::declaration).toList();
    }

    public List<FactViews.DeclarationView> members(String classQname) throws IOException {
        return run(membersQuery(classQname)).facts().stream().map(FactViews::declaration).toList();
    }

    public List<FactViews.DeclarationView> declarationsByName(String shortName) throws IOException {
        return run(declarationsByNameQuery(shortName)).facts().stream().map(FactViews::declaration).toList();
    }

    public List<FactViews.ReferenceView> referencesTo(String qname) throws IOException {
        return run(referencesToQuery(qname)).facts().stream().map(FactViews::reference).toList();
    }

    /** Calls to a declaration; each result is the call's reference. */
    public List<FactViews.ReferenceView> callsTo(String qname) throws IOException {
        return run(callsToQuery(qname)).facts().stream()
                .map(c -> FactViews.reference(FactViews.key(c).path("reference"))).toList();
    }

    public List<FactViews.ReferenceView> instantiationsOf(String classQname) throws IOException {
        return run(instantiationsOfQuery(classQname)).facts().stream()
                .map(c -> FactViews.reference(FactViews.key(c).path("reference"))).toList();
    }

    /** Declarations that extend, implement or use the given class-like declaration. */
    public List<FactViews.DeclarationView> subclasses(String classQname) throws IOException {
        return run(subclassesQuery(classQname)).facts().stream()
                .map(i -> FactViews.declaration(FactViews.key(i).path("child"))).toList();
    }

    public List<JsonNode> includesFrom(String path) throws IOException {
        return run(includesFromQuery(path)).facts();
    }

    public List<JsonNode> includersOf(String path) throws IOException {
        return run(includersOfQuery(path)).facts();
    }
}
