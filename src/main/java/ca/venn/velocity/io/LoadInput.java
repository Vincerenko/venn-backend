package ca.venn.velocity.io;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Opens the input so that a broken byte spoils only its own line, not the whole file. */
final class LoadInput {
    // An unpaired surrogate cannot be produced by valid UTF-8. Use it to mark
    // decoding errors without confusing them with a literal replacement character.
    private static final String INVALID_BYTES_MARK = "\uDFFF";

    private LoadInput() {
    }

    static BufferedReader open(Path inputPath) throws IOException {
        CharsetDecoder utf8Decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE)
                .replaceWith(INVALID_BYTES_MARK);
        return new BufferedReader(new InputStreamReader(Files.newInputStream(inputPath), utf8Decoder));
    }
}
