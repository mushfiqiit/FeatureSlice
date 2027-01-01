package featureslice.indexing.php;

import featureslice.indexing.php.antlr.PhpLexer;
import featureslice.indexing.php.antlr.PhpParser;
import org.antlr.v4.runtime.BailErrorStrategy;
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.DefaultErrorStrategy;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.RuntimeMetaData;
import org.antlr.v4.runtime.atn.PredictionMode;
import org.antlr.v4.runtime.misc.ParseCancellationException;

import java.util.ArrayList;
import java.util.List;

/**
 * Syntax checker over the vendored grammars-v4 PHP grammar (ANTLR 4).
 *
 * <p>Evaluated in milestone 2 as the preferred Java-native parser, and rejected for indexing
 * HotCRP: it reports errors in 76 of HotCRP's 630 files, all of which PHP itself accepts (see
 * {@code docs/implementation_status.md}). It stays available through
 * {@code featureslice index parser-check} so the comparison can be reproduced.
 */
public final class AntlrPhpSyntaxChecker implements PhpSyntaxChecker {
    public static final String GRAMMAR = "antlr/grammars-v4 php @ c529ed0301e2a87cb6b7579187904544efdb69a8";

    @Override
    public List<SyntaxError> check(String path, String content) {
        try {
            newParser(content, null).htmlDocument();
            return List.of();
        } catch (ParseCancellationException e) {
            List<SyntaxError> errors = new ArrayList<>();
            newParser(content, errors).htmlDocument();
            return errors;
        }
    }

    /** {@code errors == null}: fast SLL pass that bails on the first error; otherwise full LL with recovery. */
    private static PhpParser newParser(String content, List<SyntaxError> errors) {
        PhpLexer lexer = new PhpLexer(CharStreams.fromString(content));
        lexer.removeErrorListeners();
        PhpParser parser = new PhpParser(new CommonTokenStream(lexer));
        parser.removeErrorListeners();
        if (errors == null) {
            lexer.addErrorListener(new BaseErrorListener() {
                @Override
                public void syntaxError(Recognizer<?, ?> r, Object sym, int line, int col, String msg,
                                        RecognitionException e) {
                    throw new ParseCancellationException(msg);
                }
            });
            parser.getInterpreter().setPredictionMode(PredictionMode.SLL);
            parser.setErrorHandler(new BailErrorStrategy());
        } else {
            BaseErrorListener collect = new BaseErrorListener() {
                @Override
                public void syntaxError(Recognizer<?, ?> r, Object sym, int line, int col, String msg,
                                        RecognitionException e) {
                    errors.add(new SyntaxError(line, col, msg));
                }
            };
            lexer.addErrorListener(collect);
            parser.addErrorListener(collect);
            parser.getInterpreter().setPredictionMode(PredictionMode.LL);
            parser.setErrorHandler(new DefaultErrorStrategy());
        }
        return parser;
    }

    @Override
    public String description() {
        return "ANTLR " + RuntimeMetaData.VERSION + ", " + GRAMMAR;
    }
}
