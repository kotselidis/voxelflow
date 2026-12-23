# VoxelFlow

Crowds and conversation for voxel worlds, in Java, running on the GPU through [TornadoVM](https://github.com/beehive-lab/TornadoVM).

**Crowds.** One flow field gives every walkable column its best next step towards the nearest goal, so any number of mobs can share it.

**Conversation.** Villagers answer in character using a language model on your own machine, through [jitllm](https://github.com/beehive-lab/jitllm). Nothing is sent to a server, and the game never waits for a reply. Ask one to follow you, wait, go home, call the village or raise the alarm, and it does.

- `core`: the flow-field solvers. No Minecraft dependency.
- `dialogue`: villager personas, memory and the language model. No Minecraft dependency.
- `mod`: a Fabric mod for Minecraft Java Edition 26.4.1.

Distances are integers with a single correct answer, so the CPU and GPU solvers return identical fields.

## Requirements

- JDK 25
- For the GPU: a driver for Metal, CUDA or OpenCL. TornadoVM itself comes from Maven Central.
- For dialogue: a GPU and a GGUF chat model. Granite 4.0 1B (Q8_0) is recommended; see [Performance](#performance).

Gradle picks Metal on macOS and OpenCL elsewhere. `-Pgpu=cuda`, `opencl` or `metal` chooses one, and `-Pgpu=none` uses the CPU only.

## Build and test

```bash
./gradlew build
./gradlew :mod:runGametest
./gradlew :core:benchmark
./gradlew :dialogue:tryDialogue -Pmodel=/path/to/model.gguf
```

## In the game

`./gradlew :mod:runClient -Pmodel=/path/to/model.gguf` starts a development client.

- `/talk <message>` speaks to the nearest villager within 6 blocks; everyone within 16 blocks hears the answer

Say it in your own words. Villagers understand these requests:

| Request | For example | What happens |
|---|---|---|
| Follow | "Come with me" | The villager follows you |
| Wait | "Stay here" | It stands still for 30 seconds |
| Go home | "Go back to your house" | It walks to its bed, if it has one |
| Call the village | "Everyone, come here!" | Villagers within 64 blocks walk to you |
| Raise the alarm | "Zombies! Everyone inside!" | Villagers within 64 blocks run to their beds |

With operator permissions:

- `/voxelflow gather [chunks]` calls the villagers in a square of that many chunks (default 16, maximum 64) to where you stand
- `/voxelflow stop` lets them go

The GPU is used for maps of 512×512 blocks (32 chunks) and larger.

To play outside the development client, run `./gradlew gpuBundle`, add the flags in `build/gpu/jvm-flags.txt` to the game's JVM arguments, and set `model=` in `config/voxelflow.properties`.

GPU memory for TornadoVM is capped at 4 GB. Larger models need a higher `-Dtornado.device.memory`.

## Performance

Median time for a complete flow field, including transfers, on an Apple M4 Pro (Metal). The CPU solver is a bucket-queue Dijkstra on one thread with a multi-threaded direction pass.

| Map | CPU | GPU |
|---|---|---|
| Hills 128×128 | 0.44 ms | 1.27 ms |
| Hills 256×256 | 2.66 ms | 1.58 ms |
| Hills 512×512 | 10.98 ms | 3.35 ms |
| Hills 1024×1024 | 42.48 ms | 17.85 ms |
| Hills 2048×2048 | 202.83 ms | 73.58 ms |
| Single winding corridor 256×256 | 1.14 ms | 105.52 ms |

Long mazes are a poor fit for the GPU: only a few cells can make progress at a time.

Requests understood correctly, on 60 phrases that were not used while writing the prompt. A false alarm is ordinary chat mistaken for a request.

| Model (Q8_0) | Correct | False alarms | Time to decide |
|---|---|---|---|
| Granite 4.0 1B | 56 of 60 (93%) | 1 of 20 | 0.4 s |
| Qwen 3.5 0.8B | 44 of 60 (73%) | 1 of 20 | 0.14 s |

With Granite, deciding and answering together took about 0.8 to 1.1 seconds on the same machine, outside the game. Measure another model with `./gradlew :dialogue:evaluateActions -Pmodel=/path/to/model.gguf`.

## Limitations

- Only the open-air surface is mapped. Interiors, caves and water are not.
- The map is read once per command, so later block changes are not seen.
- Unloaded chunks count as blocked.
- Villagers answer one at a time, and forget conversations when the server stops.
- Small models make things up, and may forget or contradict what was said.
- Requests are sometimes misunderstood, and what a villager says may not quite match what it does.
- Any player can call or alarm the village with `/talk`.
