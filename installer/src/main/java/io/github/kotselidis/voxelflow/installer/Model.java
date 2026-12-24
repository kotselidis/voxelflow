package io.github.kotselidis.voxelflow.installer;

import io.github.kotselidis.voxelflow.installer.Contents.Download;

import java.util.List;

/** The models a player can choose. Each one is pinned to the exact file the mod was tested with. */
enum Model {
    TALK("model", "Conversation", "Villagers understand you and answer. IBM Granite 4.0 1B, Apache 2.0.", "granite",
            hub("ibm-granite/granite-4.0-1b-GGUF", "638f3dd95f5183fadecdc7b57064b5f7eb6f8b87", "granite-4.0-1b-Q8_0.gguf",
                    1737791232L, "0660c20c3d3d3672b90f0468f62dc128a82a6e3ee2ec05d310d242969be06140")),
    VOICE("voice", "Voices", "Villagers speak aloud. Inflect Micro v2, Apache 2.0.", "inflect",
            hub("remixerdec/Inflect-Micro-v2-GGUF", "d14e70b97e2a71f638822f4b44a586524274e9c7", "inflect_micro_v2_f16.gguf",
                    18713408L, "3b1a97efbb8418cfa2c913dc72777291a297ef56a3f3fd33e00f77896cf8b305"),
            hub("remixerdec/Inflect-Micro-v2-GGUF", "d14e70b97e2a71f638822f4b44a586524274e9c7", "lexicon.bin",
                    1557020L, "6d11c042231709d27a71b2e12d59d694b63dbfba66e5fe8652a1b21ecc952329")),
    HEARING("hearing", "Microphone", "Hold V to speak to villagers. NVIDIA Parakeet TDT-CTC 110M, CC BY 4.0.", "parakeet",
            hub("mudler/parakeet-cpp-gguf", "07a08a3a405d20c5434b9a1442f6e6cf571f57ad", "tdt_ctc-110m-q8_0.gguf",
                    177796224L, "614feee3a990cf0e672b0314f4da0c80ae8da9094507f5ccb7c42e43b5fc5a12"));

    /** Its name in the mod's settings. */
    final String setting;
    final String title;
    final String description;
    final String folder;
    final List<Download> files;

    Model(String setting, String title, String description, String folder, Download... files) {
        this.setting = setting;
        this.title = title;
        this.description = description;
        this.folder = folder;
        this.files = List.of(files);
    }

    long size() {
        return files.stream().mapToLong(Download::size).sum();
    }

    private static Download hub(String repository, String revision, String name, long size, String sha256) {
        return new Download(name, size, sha256, "https://huggingface.co/" + repository + "/resolve/" + revision + "/" + name);
    }
}
