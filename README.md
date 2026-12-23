# VoxelFlow

Crowd movement for voxel worlds, in Java, with the pathfinding solved on the GPU through [TornadoVM](https://github.com/beehive-lab/TornadoVM).

One flow field gives every walkable column its best next step towards the nearest goal, so any number of mobs can share it.

- `core`: the flow-field solvers. No Minecraft dependency.
- `mod`: a Fabric mod for Minecraft Java Edition 26.4.1.

Distances are integers with a single correct answer, so the CPU and GPU solvers return identical fields.

## Requirements

- JDK 25
- Optional, for the GPU: a TornadoVM 8.3.0 SDK (`jdk22plus` build), with `TORNADOVM_HOME` pointing to it. Without it everything runs on the CPU.

## Build and test

```bash
./gradlew build
./gradlew :mod:runGametest
./gradlew :core:benchmark
```

## In the game

`./gradlew :mod:runClient` starts a development client. With operator permissions:

- `/voxelflow gather [chunks]` calls the villagers in a square of that many chunks (default 16, maximum 64) to where you stand
- `/voxelflow stop` lets them go

The GPU is used for maps of 512×512 blocks (32 chunks) and larger.

To use the GPU outside the development client, start the game with the flags in `$TORNADOVM_HOME/tornado-argfile` plus `-Dfabric.systemLibraries=<path to tornado-api-8.3.0.jar>`.

## Performance

Median time for a complete solve, including transfers, on an Apple M4 Pro (Metal). The CPU solver is a bucket-queue Dijkstra on one thread with a multi-threaded direction pass.

| Map | CPU | GPU |
|---|---|---|
| Hills 128×128 | 0.70 ms | 0.67 ms |
| Hills 256×256 | 2.73 ms | 1.60 ms |
| Hills 512×512 | 10.96 ms | 3.36 ms |
| Hills 1024×1024 | 42.45 ms | 16.90 ms |
| Hills 2048×2048 | 201.22 ms | 73.93 ms |
| Single winding corridor 256×256 | 1.15 ms | 104.53 ms |

Long mazes are a poor fit for the GPU: only a few cells can make progress at a time.

## Limitations

- Only the open-air surface is mapped. Interiors, caves and water are not.
- The map is read once per command, so later block changes are not seen.
- Unloaded chunks count as blocked.
