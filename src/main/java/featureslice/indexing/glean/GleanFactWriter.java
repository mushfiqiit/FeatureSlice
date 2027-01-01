package featureslice.indexing.glean;

import com.fasterxml.jackson.core.JsonEncoding;
import com.fasterxml.jackson.core.JsonGenerator;
import featureslice.indexing.php.FileFacts;
import featureslice.indexing.php.PhpDeclaration;
import featureslice.indexing.php.PhpInclude;
import featureslice.indexing.php.PhpInheritance;
import featureslice.indexing.php.PhpReference;
import featureslice.indexing.php.ReferenceKind;
import featureslice.indexing.php.SourceLocation;
import featureslice.model.Json;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Writes resolved PHP facts as a Glean JSON batch for the {@code fsphp.1} schema.
 *
 * <p>Format (Glean "writing data"): a list of {@code {"predicate": "fsphp.X.1", "facts": [...]}};
 * facts may carry an {@code "id"} and reference earlier facts by id. Enums are written as their
 * index, {@code maybe} fields are omitted when absent. Predicate groups are emitted in dependency
 * order so every reference points to an earlier fact; all facts go to one file because fact ids
 * are only meaningful within a single batch.
 */
public final class GleanFactWriter {
    /** Identity and provenance of the index, written as the single {@code fsphp.IndexInfo} fact. */
    public record IndexInfo(String repository, String commit, String indexer, String parser, String phpVersion,
                            String createdAt) {}

    private long nextId = 1;
    private final Map<String, Long> fileIds = new HashMap<>();
    private final Map<PhpDeclaration, Long> declIds = new IdentityHashMap<>();
    private final Map<PhpReference, Long> refIds = new IdentityHashMap<>();
    private final Map<PhpInheritance, Long> inhIds = new IdentityHashMap<>();
    private final Map<String, Long> counts = new LinkedHashMap<>();

    /**
     * @param allFiles every repository file (for {@code fsphp.File}); PHP files also get FileInfo
     * @return number of facts written per predicate
     */
    public Map<String, Long> write(Path out, IndexInfo info, List<String> allFiles, List<FileFacts> files)
            throws IOException {
        try (JsonGenerator g = Json.mapper().getFactory().createGenerator(out.toFile(), JsonEncoding.UTF8)) {
            g.writeStartArray();

            group(g, "IndexInfo", () -> {
                fact(g, null, () -> {
                    g.writeStartObject();
                    g.writeStringField("repository", info.repository());
                    g.writeStringField("commit", info.commit());
                    g.writeStringField("indexer", info.indexer());
                    g.writeStringField("parser", info.parser());
                    g.writeStringField("phpVersion", info.phpVersion());
                    g.writeStringField("createdAt", info.createdAt());
                    g.writeEndObject();
                });
            });

            group(g, "File", () -> {
                for (String f : allFiles) {
                    long id = nextId++;
                    fileIds.put(f, id);
                    fact(g, id, () -> g.writeString(f));
                }
            });

            group(g, "FileInfo", () -> {
                for (FileFacts f : files) {
                    fact(g, null, () -> {
                        g.writeStartObject();
                        g.writeNumberField("file", fileId(f.path));
                        g.writeStringField("sha256", f.sha256);
                        g.writeNumberField("lines", f.lines);
                        g.writeNumberField("bytes", f.bytes);
                        g.writeNumberField("category", f.category.glean());
                        g.writeNumberField("parseErrors", f.parseErrors);
                        g.writeEndObject();
                    });
                }
            });

            group(g, "Declaration", () -> {
                for (FileFacts f : files) {
                    for (PhpDeclaration d : f.declarations) {
                        long id = nextId++;
                        declIds.put(d, id);
                        fact(g, id, () -> {
                            g.writeStartObject();
                            g.writeStringField("qname", d.qname());
                            g.writeStringField("name", d.name());
                            g.writeNumberField("kind", d.kind().glean());
                            g.writeFieldName("location");
                            location(g, d.location());
                            if (d.container() != null) {
                                g.writeNumberField("container", declId(d.container()));
                            }
                            g.writeArrayFieldStart("modifiers");
                            for (String m : d.modifiers()) {
                                g.writeString(m);
                            }
                            g.writeEndArray();
                            g.writeEndObject();
                        });
                    }
                }
            });

            group(g, "FileDeclaration", () -> {
                for (FileFacts f : files) {
                    for (PhpDeclaration d : f.declarations) {
                        fact(g, null, () -> pair(g, "file", fileId(f.path), "declaration", declId(d)));
                    }
                }
            });

            group(g, "DeclarationName", () -> {
                for (FileFacts f : files) {
                    for (PhpDeclaration d : f.declarations) {
                        fact(g, null, () -> {
                            g.writeStartObject();
                            g.writeStringField("lowerName", d.name().toLowerCase(Locale.ROOT));
                            g.writeNumberField("declaration", declId(d));
                            g.writeEndObject();
                        });
                    }
                }
            });

            group(g, "Member", () -> {
                for (FileFacts f : files) {
                    for (PhpDeclaration d : f.declarations) {
                        if (d.container() != null) {
                            fact(g, null, () -> pair(g, "container", declId(d.container()), "member", declId(d)));
                        }
                    }
                }
            });

            group(g, "Reference", () -> {
                for (FileFacts f : files) {
                    for (PhpReference r : f.references) {
                        long id = nextId++;
                        refIds.put(r, id);
                        fact(g, id, () -> {
                            g.writeStartObject();
                            g.writeNumberField("kind", r.kind.glean());
                            g.writeStringField("name", r.name);
                            g.writeStringField("receiver", r.receiver);
                            g.writeFieldName("location");
                            location(g, r.location);
                            if (r.enclosing != null) {
                                g.writeNumberField("enclosing", declId(r.enclosing));
                            }
                            g.writeNumberField("resolution", r.resolution.glean());
                            g.writeArrayFieldStart("targets");
                            for (PhpDeclaration t : r.targets) {
                                g.writeNumber(declId(t));
                            }
                            g.writeEndArray();
                            g.writeEndObject();
                        });
                    }
                }
            });

            group(g, "ReferenceTarget", () -> {
                for (FileFacts f : files) {
                    for (PhpReference r : f.references) {
                        for (PhpDeclaration t : r.targets) {
                            fact(g, null, () -> pair(g, "target", declId(t), "reference", refIds.get(r)));
                        }
                    }
                }
            });

            group(g, "Call", () -> {
                for (FileFacts f : files) {
                    for (PhpReference r : f.references) {
                        if (r.isCall()) {
                            fact(g, null, () -> {
                                g.writeStartObject();
                                g.writeNumberField("reference", refIds.get(r));
                                g.writeNumberField("callKind", switch (r.kind) {
                                    case FUNCTION_CALL -> 0;
                                    case METHOD_CALL -> 1;
                                    default -> 2;
                                });
                                g.writeNumberField("argumentCount", Math.max(0, r.argumentCount));
                                g.writeBooleanField("nullsafe", r.nullsafe);
                                g.writeEndObject();
                            });
                        }
                    }
                }
            });

            group(g, "Instantiation", () -> {
                for (FileFacts f : files) {
                    for (PhpReference r : f.references) {
                        if (r.kind == ReferenceKind.INSTANTIATION) {
                            fact(g, null, () -> {
                                g.writeStartObject();
                                g.writeNumberField("reference", refIds.get(r));
                                g.writeNumberField("argumentCount", Math.max(0, r.argumentCount));
                                if (r.anonymousClass != null) {
                                    g.writeNumberField("anonymousClass", declId(r.anonymousClass));
                                }
                                g.writeEndObject();
                            });
                        }
                    }
                }
            });

            group(g, "Inheritance", () -> {
                for (FileFacts f : files) {
                    for (PhpInheritance h : f.inheritances) {
                        long id = nextId++;
                        inhIds.put(h, id);
                        fact(g, id, () -> {
                            g.writeStartObject();
                            g.writeNumberField("child", declId(h.child));
                            g.writeNumberField("kind", h.kind.glean());
                            g.writeStringField("parentName", h.parentName);
                            g.writeFieldName("location");
                            location(g, h.location);
                            g.writeNumberField("resolution", h.resolution.glean());
                            g.writeArrayFieldStart("parents");
                            for (PhpDeclaration p : h.parents) {
                                g.writeNumber(declId(p));
                            }
                            g.writeEndArray();
                            g.writeEndObject();
                        });
                    }
                }
            });

            group(g, "InheritanceTarget", () -> {
                for (FileFacts f : files) {
                    for (PhpInheritance h : f.inheritances) {
                        for (PhpDeclaration p : h.parents) {
                            fact(g, null, () -> pair(g, "parent", declId(p), "inheritance", inhIds.get(h)));
                        }
                    }
                }
            });

            group(g, "Include", () -> {
                for (FileFacts f : files) {
                    for (PhpInclude i : f.includes) {
                        fact(g, null, () -> {
                            g.writeStartObject();
                            g.writeNumberField("file", fileId(i.file()));
                            g.writeNumberField("kind", i.kind().glean());
                            g.writeStringField("expression", i.expression());
                            g.writeFieldName("location");
                            location(g, i.location());
                            if (i.enclosing() != null) {
                                g.writeNumberField("enclosing", declId(i.enclosing()));
                            }
                            g.writeNumberField("resolution", i.resolution().glean());
                            if (i.target() != null) {
                                g.writeNumberField("target", fileId(i.target()));
                            }
                            g.writeEndObject();
                        });
                    }
                }
            });

            g.writeEndArray();
        }
        return Map.copyOf(counts);
    }

    private interface Body {
        void write() throws IOException;
    }

    private String current;

    private void group(JsonGenerator g, String predicate, Body body) throws IOException {
        current = GleanSchema.predicate(predicate);
        counts.put(current, 0L);
        g.writeStartObject();
        g.writeStringField("predicate", current);
        g.writeArrayFieldStart("facts");
        body.write();
        g.writeEndArray();
        g.writeEndObject();
    }

    private void fact(JsonGenerator g, Long id, Body key) throws IOException {
        g.writeStartObject();
        if (id != null) {
            g.writeNumberField("id", id);
        }
        g.writeFieldName("key");
        key.write();
        g.writeEndObject();
        counts.merge(current, 1L, Long::sum);
    }

    private static void pair(JsonGenerator g, String a, long ia, String b, long ib) throws IOException {
        g.writeStartObject();
        g.writeNumberField(a, ia);
        g.writeNumberField(b, ib);
        g.writeEndObject();
    }

    private void location(JsonGenerator g, SourceLocation l) throws IOException {
        g.writeStartObject();
        g.writeNumberField("file", fileId(l.file()));
        g.writeNumberField("startLine", l.startLine());
        g.writeNumberField("startColumn", l.startColumn());
        g.writeNumberField("endLine", l.endLine());
        g.writeNumberField("endColumn", l.endColumn());
        g.writeEndObject();
    }

    private long fileId(String path) {
        Long id = fileIds.get(path);
        if (id == null) {
            throw new IllegalStateException("File fact missing for " + path);
        }
        return id;
    }

    private long declId(PhpDeclaration d) {
        Long id = declIds.get(d);
        if (id == null) {
            throw new IllegalStateException("Declaration referenced before it was written: " + d);
        }
        return id;
    }
}
