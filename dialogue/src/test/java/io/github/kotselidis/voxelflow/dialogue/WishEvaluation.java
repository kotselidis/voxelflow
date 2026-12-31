package io.github.kotselidis.voxelflow.dialogue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

/** Prints how often a model gets a wish right, and every mistake. */
public final class WishEvaluation {
    private record Result(Wish expected, Wish actual, String phrase) {
    }

    private WishEvaluation() {
    }

    private static Wish read(String words) {
        String[] w = words.split(" ");
        return new Wish(Wish.Kind.valueOf(w[0]), Wish.Size.valueOf(w[1]), Wish.Mood.valueOf(w[2]), Wish.Place.valueOf(w[3]));
    }

    public static void main(String[] args) throws Exception {
        List<String> lines;
        try (InputStream in = WishEvaluation.class.getResourceAsStream("/wishes-" + args[1] + ".txt")) {
            lines = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        }
        try (JitllmDialogueModel model = new JitllmDialogueModel(Path.of(args[0]))) {
            long start = System.nanoTime();
            List<Result> results = lines.stream().map(line -> {
                String[] parts = line.split("\\|", 2);
                return new Result(read(parts[0]), model.wish(parts[1]), parts[1]);
            }).toList();
            double ms = (System.nanoTime() - start) / 1e6 / results.size();
            List<Result> wrong = results.stream().filter(r -> !r.actual.equals(r.expected)).toList();
            System.out.printf("%s, %s wishes: %d/%d entirely right, %d/%d the right kind, %.0f ms each%n",
                    Path.of(args[0]).getFileName(), args[1], results.size() - wrong.size(), results.size(),
                    results.stream().filter(r -> r.actual.kind() == r.expected.kind()).count(), results.size(), ms);
            wrong.forEach(r -> System.out.printf("  wanted %s, got %s: %s%n", r.expected, r.actual, r.phrase));
        }
    }
}
