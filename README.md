<img src="logo/logo.svg" width="128" alt="VoxelFlow logo: a whirlwind of blocks">

# VoxelFlow

Crowds and conversation for voxel worlds, in Java, running on the GPU through [TornadoVM](https://github.com/beehive-lab/TornadoVM).

**Crowds.** One flow field gives every walkable column its best next step towards the nearest goal, so any number of mobs can share it. They keep their distance from each other and find a new way when blocks change. Villagers put their own plans on hold while they walk with a crowd, which makes big crowds much cheaper.

**Conversation.** Each villager has its own name and answers in character using a language model on your own machine, through [jitllm](https://github.com/beehive-lab/jitllm). Nothing is sent to a server, and the game never waits for a reply. Ask one to follow you, wait, go home, call the village or raise the alarm, and it does. Calls and alarms spread by word of mouth from villager to villager.

**Trust.** Every villager has a small neural network of its own that learns, while you play, whose warnings to believe. A whole village trains together on the GPU through [jitNN](https://github.com/beestream-ai/jitNN).

**Rumours.** Tell one villager a story and it goes from mouth to mouth, growing with every retelling, until it comes back to you.

**Voices.** Villagers say their lines out loud, each in a voice of its own. A small speech model runs inside the game through [jinfer](https://github.com/qxoticai/qxotic), on the CPU. Without it, a simple synthesiser on the GPU gives them stylised voices.

**Listening.** Hold a key and speak, and the nearest villager hears you. A speech recognition model writes down your words inside the game, also through jinfer and on the CPU.

**Highlands.** A world type of rolling, blossoming hills. The demo village settles into the slope it is given: every house gets a terrace of its own, and stairs lead down to the square.

**Light.** Shaders show the flow field as light that runs over the ground to where the crowd is going, whip up a TornadoVM under a slowly turning storm cloud, and give the whole game a cinematic look: sun rays, valley mist, shadows from the sun and from clouds, and darker corners. In the rain the ground gets wet, and puddles mirror the houses and the sky. Lightning lights up the cloud, the TornadoVM and the land around it. They need no other mod. With `graphics=tornadovm`, TornadoVM itself paints the TornadoVM: a Java kernel follows the line of sight through every pixel, up to sixty times a second. Another one whirls up to 32,768 leaves, petals and bits of the ground around it, in the colours of the blocks below.

**Faces.** Villagers show how they feel. They blink, glance around, look at whoever is talking and frown at news they do not believe, and their lips move with their voices. They have hands to talk with, knees to run on, and throw their arms up when a TornadoVM comes. The faces are made from the villager texture you have, so clothes and resource packs still fit. Children, and villagers more than 40 blocks away, look as they always did.

**Volcano.** Ask for "a huge angry volcano behind the village", typed or spoken, and one rises out of the ground, throws up ash and glowing rocks, and pours lava. The language model only fills in what kind it is, how big, in what mood and where; the game builds it. The lava is simulated on the GPU: it runs down the gullies, fills the hollows of the real land, cools and turns to rock, while villagers run from it. `/undo` puts back every block that changed.

**Hands.** Or make a volcano with your hands, in front of a camera. Point at the ground, pinch, and lift: an outline of light follows your fingers and shows the very mountain that you will get. Hold up a second hand and move it away to make it wider, let go to build it, and make a fist to let it erupt. Two neural networks find your fingers on the GPU, in Java through jitNN.

**Escape.** Villagers who are outside run from a TornadoVM. As it moves, their flow field is solved again five times a second, so their ways bend around it and around where they expect it next. Nobody tells them where it is going: a recurrent network learns its ways while they watch, through [jitNN](https://github.com/beestream-ai/jitNN) on the GPU, and gets better with every TornadoVM. You can steer one yourself and try to catch them, while they learn your habits.

- `core`: the flow-field solvers. No Minecraft dependency.
- `dialogue`: villager personas, memory and the language model. No Minecraft dependency.
- `forecast`: the network that learns where a TornadoVM goes. No Minecraft dependency.
- `trust`: the networks that learn whom to believe. No Minecraft dependency.
- `voice`: speaking and listening.
- `hands`: finds the player's hands in the pictures of a camera, and says what they want. It does not depend on Minecraft.
- `installer`: adds the mod to the Minecraft launcher.
- `logo`: the logo, drawn by `draw.py`. No Minecraft dependency.
- `mod`: a Fabric mod for Minecraft Java Edition 26.4.1.

Distances are integers with a single correct answer, so the CPU and GPU solvers return identical fields.

## Install

For Macs with Apple silicon and Minecraft: Java Edition 26.4.1. Start the Minecraft launcher once, close it, and run the installer. It adds a VoxelFlow profile with its own game folder, so other profiles, mods and worlds are left alone. You choose which models to download: conversation (1.7 GB), voices (20 MB) and microphone (178 MB). Every download is checked, and one that was interrupted continues where it stopped.

```
./gradlew :installer:macApp   # installer/build/app: a disk image that needs no Java
./gradlew :installer:jar      # installer/build/libs: the same as a jar, also for the command line with --install or --remove
```

The disk image is not signed, so macOS asks for confirmation in System Settings, under Privacy & Security, the first time it is opened. Removing VoxelFlow keeps its worlds and settings. If the microphone stays silent, macOS may not let the launcher use it.

## Requirements

- JDK 25
- For the GPU: a driver for Metal, CUDA or OpenCL. TornadoVM itself comes from Maven Central.
- For dialogue: a GPU and a GGUF chat model. Granite 4.0 1B (Q8_0) is recommended; see [Performance](#performance).
- For natural voices: a folder with `inflect_micro_v2_f16.gguf` and `lexicon.bin` from [Inflect Micro v2](https://huggingface.co/remixerdec/Inflect-Micro-v2-GGUF) (20 MB).
- For speaking to villagers: a microphone and `tdt_ctc-110m-q8_0.gguf` from [parakeet-cpp-gguf](https://huggingface.co/mudler/parakeet-cpp-gguf) (178 MB, English). It is NVIDIA's [Parakeet TDT-CTC 110M](https://huggingface.co/nvidia/parakeet-tdt_ctc-110m), under CC-BY-4.0.

Gradle picks Metal on macOS and OpenCL elsewhere. `-Pgpu=cuda`, `opencl` or `metal` chooses one, and `-Pgpu=none` uses the CPU only.

## Build and test

```bash
./gradlew build
./gradlew :mod:runGametest
./gradlew :core:benchmark
./gradlew :core:movingTargets
./gradlew :core:lava                   # compares the CPU and GPU at moving lava
./gradlew :forecast:evaluateForecast   # add -Ppilots=true for whirlwinds that made-up players steer
./gradlew :trust:evaluateTrust
./gradlew :voice:trySpeech -Pvoice=/path/to/voice/folder   # speaks a few lines to voice/build/speech
./gradlew :voice:tryHearing -Phearing=/path/to/parakeet.gguf   # listens for five seconds and prints what you said
./gradlew :hands:tryHands               # opens the camera page and prints what your hands do
./gradlew :mod:runDemo -Pmodel=/path/to/model.gguf   # plays the storm scene in the game and logs frame times
./gradlew :mod:runDemo -Pscene=film -Pmodel=/path/to/model.gguf   # films the storm scene to mod/build/demo/film; needs ffmpeg
./gradlew :mod:runDemo -Pscene=story -Pmodel=/path/to/model.gguf -Pvoice=/path/to/voice/folder  # films 2,000 villagers, a rumour, false alarms, a real storm and a zombie attack
./gradlew :mod:jar gpuBundle && python3 film/edit.py  # adds titles, explanations, music and voices to that film, and makes a short cut; needs numpy and Pillow
./gradlew :mod:runDemo -Pscene=live -Pmodel=/path/to/model.gguf -Pvoice=/path/to/voice/folder -Phearing=/path/to/parakeet.gguf  # films while you play: /action starts, /cut stops
python3 film/edit.py --live                           # adds the voices to your live take
./gradlew :mod:runDemo -Pscene=highlands              # films a village in the hills, a visible flow field and a TornadoVM; -Pparts=flow,escape plays only those
./gradlew :mod:runDemo -Pscene=highlands -Pparts=volcano -Pmodel=/path/to/model.gguf   # a volcano behind the village; -Pwish="..." asks for another
./gradlew :mod:runDemo -Pscene=crowd-load             # sends up to 6,000 mobs across a 1024×1024 map
./gradlew :dialogue:tryDialogue -Pmodel=/path/to/model.gguf
```

## In the game

`./gradlew :mod:runClient -Pmodel=/path/to/model.gguf` starts a development client. Add `-Pvoice=/path/to/voice/folder` for natural voices, and `-Phearing=/path/to/parakeet.gguf` to speak to villagers yourself.

- Hold **V** and speak to the nearest villager within 6 blocks; your words appear while you talk. The key can be changed in the game's controls.
- Hold **B** and say what to create, the same as `/create` below. This needs operator permissions
- Press **H** to use your hands. A page opens in your browser: allow the camera there, leave the page open, and go back to the game. Building needs operator permissions and TornadoVM. The first time, two networks of 8 MB in all are downloaded to `~/.cache/voxelflow`. Sit about an arm's length from the camera, and turn off Center Stage on a Mac, which zooms in on you. Your hands are drawn small, however near they are. The outline turns red where a volcano cannot rise, and to change your mind, lower your hand to the ground before you let go. Such a volcano smokes until you make a fist, from an open hand. Press **H** again to turn the camera off
- Press **K** to switch the cinematic look on or off. `look=cinematic` in `config/voxelflow.properties` starts with it on. Shadows and reflections only know what is in the picture, so they may change at its edges. *Hide Lightning Flashes* in the accessibility settings turns the flashes off.
- Press **J** to switch between solving flow fields on the GPU and on the CPU. The fields are the same, only the time differs. This needs the permission to use `/voxelflow`
- `graphics=tornadovm` in the same file has Java kernels on TornadoVM paint the TornadoVM, instead of a shader, and move the debris around it. Without TornadoVM the shader does it anyway, and there is no debris. In the demo scenes, `-Pgraphics=tornadovm` does the same.
- `villagers=plain` in the same file draws villagers as the game does, for example for a resource pack that changes their shape. In the demo scenes, `-Pvillagers=plain` does the same.
- `/talk <message>` speaks to the nearest villager within 6 blocks; the answer appears above its head as it is written, and in chat for everyone within 16 blocks
- `/gossip <story>` tells the nearest villager a story, which six villagers in turn retell in their own way

Say it in your own words. Villagers understand these requests:

| Request | For example | What happens |
|---|---|---|
| Follow | "Come with me" | The villager follows you |
| Wait | "Stay here" | It stands still for 30 seconds |
| Go home | "Go back to your house" | It walks to its bed, if it has one |
| Call the village | "Everyone, come here!" | Villagers within 64 blocks walk to you |
| Raise the alarm | "Zombies! Everyone inside!" | Villagers within 64 blocks run to their beds and stay there for a minute, or until a thunderstorm ends |

Villagers remember how your warnings turn out. If the storm or the monsters you warned of do not turn up within 30 seconds, those who hid come back to complain, and most will not believe the same warning again. A few forgive the first lie. Each villager learns from its last 16 warnings: who gave them, whether they were about a storm or monsters, and whether it was raining or dark. One lie about a storm makes most of them doubt you about monsters too, but if your monster warnings keep proving true, they learn to believe those and still ignore the storms. Being right wins trust back, though after several lies it takes more than once. Somebody who has never lied to a villager is always believed, and so is danger it can see. The warnings are saved with the world, separately for each villager.

Without a GPU, simple rules decide instead: most villagers are fooled once, a few twice, and one true warning restores their trust.

With operator permissions:

- `/create <words>` makes a volcano, for example `/create a small smoking volcano on my left`. It can be small, medium or huge (about 35, 60 or 90 blocks wide); sleeping, smoking or erupting; and in front of you, behind you, to your left or right, or by the village. Without a language model, simple keywords decide. It looks for dry, natural ground close to there, and refuses if there is none. There can be one at a time. An eruption lasts a minute, and the lava has turned to rock about a minute later, except in the crater. Lava flows round buildings, sets nothing on fire and does not hurt villagers who run from it, but it does burn players in survival mode
- `/undo` lets the volcano sink and puts the land back, along with trees and flowers. Whatever was built in its place since is lost
- `/voxelflow gather [chunks]` calls the villagers in a square of that many chunks (default 16, maximum 64) to where you stand
- `/voxelflow trust` tells you how many villagers within 64 blocks would believe you, about a storm and about monsters
- `/voxelflow trust show` puts a cloud (storms) and a skull (monsters) above every villager, from red to green by how far it would believe you; `/voxelflow trust hide` removes them
- `/voxelflow stop` lets them go
- `/voxelflow flow show` lights up the way that the latest crowd takes, up to 80 blocks from its goal; `/voxelflow flow hide` turns the light off. The light is red where there is danger. A corner of the screen shows how long a field takes to solve on the GPU and on the CPU, once each has been used, and how many are walking. While a TornadoVM is there, it also shows by how many blocks the network and a simple rule are usually off, three seconds ahead
- `/voxelflow solver gpu` and `/voxelflow solver cpu` choose where flow fields are solved, `/voxelflow solver switch` changes from one to the other, and `/voxelflow solver auto` goes by the size of the map again
- `/voxelflow demo` builds a village with 50 villagers around you, on flat ground or on a hillside. It levels the ground and fells the trees in its way, and refuses to start where it sees water or anything but natural ground and plants. It cannot tell a wall of earth or logs from nature, so keep it away from those
- `/voxelflow demo storm` starts a thunderstorm
- `/voxelflow demo tornado` starts one with a TornadoVM that wanders round the place where you stand for a minute and a half. It harms nobody, but villagers outside run from it, to the middle of its circle or out of it
- `/voxelflow show` shows you everything in about two and a half minutes: a crowd on its way, the GPU against the CPU, a TornadoVM and those who run from it, and then you steer it yourself. Stand in the middle of a village, or on open, natural ground for the show to build one. 300 guests come for it and leave afterwards; the weather changes, and is calm again at the end. Sneak to leave
- `/voxelflow fly` lets you steer a TornadoVM for a minute and a half, up to 84 blocks from where you stand. Walk with the usual keys and look around with the mouse. Every villager you get close to is whirled up and floats down again unharmed. The others run from where they expect you, which is red on the ground, and learn your habits from one flight to the next. Sneak to stop

For hills, choose the world type VoxelFlow Highlands when you create a world.

For a show in your own words, build the village, start the storm and tell someone: `/talk A TornadoVM is coming! Everyone, get inside!` Villagers take a TornadoVM for a storm, and an ordinary "A storm is coming!" works too.

The GPU is used for maps of 512×512 blocks (32 chunks) and larger.

To set up another launcher by hand, run `./gradlew gpuBundle` and add the flags in `build/gpu/jvm-flags.txt` to the game's JVM arguments. The models are set in `config/voxelflow.properties`: `model=` for conversation, `voice=` for the folder with the speech model, and `hearing=` for speech recognition.

GPU memory for TornadoVM is capped at 4 GB. Larger models need a higher `-Dtornado.device.memory`.

## Forecasts

How many blocks a forecast is off three seconds ahead, on average over five series of four whirlwinds that wander differently each time. The network learns nothing beforehand, only while it watches, and is not shown where a whirlwind will go. Each takes 90 seconds.

| Whirlwind | Straight on | Keeps turning | Learned |
|---|---|---|---|
| First | 8.6 | 7.5 | 5.8 |
| Second | 8.4 | 7.2 | 5.3 |
| Third | 9.3 | 8.0 | 5.1 |
| Fourth | 8.0 | 6.8 | 3.9 |

Players have habits as well. The same for made-up players, who go from one villager to the next, each with their own way of turning and swerving, over five players with four flights each:

| Flight | Straight on | Keeps turning | Learned |
|---|---|---|---|
| First | 11.1 | 17.4 | 12.7 |
| Second | 11.3 | 17.3 | 9.1 |
| Third | 11.6 | 17.4 | 9.2 |
| Fourth | 12.4 | 17.3 | 9.4 |

Learning and forecasting twice a second takes about 9 ms each time on an Apple M4 Pro. Villagers go by the network as long as it has been better than the rule that the whirlwind keeps turning as it does now. Without a GPU they always go by that rule.

## Performance

Median time for a complete flow field, including transfers, on an Apple M4 Pro (Metal). The CPU solver is a bucket-queue Dijkstra on one thread with a multi-threaded direction pass.

| Map | CPU | GPU |
|---|---|---|
| Hills 128×128 | 0.62 ms | 0.58 ms |
| Hills 256×256 | 3.54 ms | 1.55 ms |
| Hills 512×512 | 11.83 ms | 6.94 ms |
| Hills 1024×1024 | 46.22 ms | 10.48 ms |
| Hills 2048×2048 | 213.51 ms | 35.77 ms |
| Single winding corridor 256×256 | 1.24 ms | 156.41 ms |

The 512×512 GPU time varied between 3.4 and 6.9 ms from run to run. Long mazes are a poor fit for the GPU: only a few cells can make progress at a time.

Several crowds with their own moving targets need a field each. The GPU solver can take them as one batch, `new GpuFlowFieldSolver(width, depth, batch).solveAll(terrains)`, and only visits the parts of the maps near a wavefront. Median time to refresh all fields on hills of 1024×1024, on the same machine; the CPU figures are from its fastest run:

| Crowds | CPU, one at a time | CPU, 8 threads | GPU, batched |
|---|---|---|---|
| 1 | 49 ms | 50 ms | 12 ms |
| 4 | 197 ms | 60 ms | 32 ms |
| 8 | 397 ms | 76 ms | 57 ms |
| 16 | 795 ms | 153 ms | 108 ms |

The mod solves one field at a time.

Frames per second in the highlands scene with 50 villagers and the cinematic look, at 2560×1440 on the same machine. 120 appears to be the display's limit.

| Scene | Improved transparency | Without it |
|---|---|---|
| Village | 120 | 120 |
| Village with a visible flow field | 120 | 120 |
| Storm and TornadoVM, painted by TornadoVM, with debris | 115 | 120 |
| Storm and TornadoVM, drawn by the shader | 103 | 120 |

1,200 villagers standing close together right in front of the camera, with the cinematic look and improved transparency, run at 81 frames per second, and at 113 with `villagers=plain`.

With `graphics=tornadovm`, painting one picture of 480×672 pixels takes 1.2 ms including transfers, and no frame waits for it.

Requests understood correctly, on 60 phrases that were not used while writing the prompt. A false alarm is ordinary chat mistaken for a request.

| Model (Q8_0) | Correct | False alarms | Time to decide |
|---|---|---|---|
| Granite 4.0 1B | 56 of 60 (93%) | 1 of 20 | 0.4 s |
| Qwen 3.5 0.8B | 44 of 60 (73%) | 1 of 20 | 0.14 s |

With Granite, deciding and answering together took about 0.8 to 1.1 seconds on the same machine, outside the game. Measure another model with `./gradlew :dialogue:evaluateActions -Pmodel=/path/to/model.gguf`.

Wishes for a volcano, on 26 phrases that were not used while writing the prompt: Granite 4.0 1B knew in 23 whether to make one, to undo it or to do nothing, and in 22 got the size, mood and place right as well. It took 1 second each. Twice it took a wish for a sleeping volcano for an undo. Measure another model with `./gradlew :dialogue:evaluateWishes -Pmodel=/path/to/model.gguf`.

Moving lava by eight steps on a map of 256×256 blocks takes 1.3 ms on the GPU and 3.2 ms on the CPU, and on 512×512 blocks 2.2 and 12.7 ms, including transfers. A huge volcano that erupts next to the village, with 250 villagers and the cinematic look, ran at 120 frames per second or more, with a server tick of about 11 ms.

Finding hands takes about 4 ms for a picture with one hand and 6 ms with two. With the camera on, a scene with 200 villagers and the cinematic look went from 171 to 158 frames per second, and no frame took longer than 16.7 ms.

How often a villager judges a warning rightly, after its first four from players with a habit. 64 villagers, 12 warnings each, average of two runs that were not used for tuning.

| The player | Simple rules | Learned |
|---|---|---|
| Always honest | 100% | 100% |
| Always lying | 100% | 99% |
| One honest and one lying player | 99% | 96% |
| Lies about storms only | 49% | 95% |
| Honest only in the rain | 49% | 90% |

Training 64 villagers takes about 50 ms on an M4 Pro, on a background thread, plus under a second the first time while the kernels compile.

The storm scene with 50 villagers and Granite 4.0 1B on the same machine, in a small window. Every part ran at 120 frames per second, which appears to be the display's limit.

| Scene | Frame time, median | 99th percentile | Server tick, 99th percentile |
|---|---|---|---|
| Nobody talking | 8.2 ms | 9.7 ms | 5.5 ms |
| A villager talking | 8.2 ms | 10.1 ms | 5.9 ms |
| Everyone walking to the square | 8.1 ms | 9.9 ms | 5.0 ms |
| Everyone running home in the storm | 8.2 ms | 9.9 ms | 4.0 ms |

In a run without that limit, a villager talking lowered the frame rate from 787 to 454 frames per second with the same view, so the language model does take GPU time from the game. Slower GPUs will notice it more.

Large crowds crossing a flat 1024×1024 map on the same machine, with a view distance of 32 chunks. The game needs each tick to finish within 50 ms to run at full speed.

| Mobs | Villagers: tick, median | Husks: tick, median | Frames per second |
|---|---|---|---|
| 1,000 | 14 ms | 14 ms | 120 or more |
| 2,000 | 24 ms | 23 ms | 90 to 120 |
| 4,000 | 46 ms | 44 ms | 94 to 101 |
| 6,000 | 63 ms | 60 ms | 31 to 77 |

About 4,000 is the most this machine can move at full speed, with some ticks already running over. Steering the crowd takes 4 to 13% of the server's time; most of the rest is Minecraft moving and colliding the mobs.

A line of about three seconds typically takes 0.3 seconds to speak with the speech model, in the game on the same machine, and up to 1.4 when much else is going on, and 7 to 21 ms with the simple synthesiser.

Writing down what a player says took 0.1 to 0.3 seconds in the game. On 62 short lines from eight synthetic voices, 304 of 308 words were right. Real voices have not been measured.

## Limitations

- Only the open-air surface is mapped. Interiors, caves and water are not.
- Block changes are noticed within a few seconds.
- Apart from the villager you speak to, only the first five to react find their own words. The others use stock lines.
- The language model does not decide whom to believe. It only puts the decision into words.
- Warnings are sorted into storms, monsters and everything else by English keywords.
- The speech model has one English voice. Villagers differ in pitch and speed, and unusual words may be mispronounced.
- The microphone is only open while the key is held, and recordings stay in memory, except in a live take, which saves them with the film. The words are sent to the game's server like any other chat.
- Villagers' voices from loudspeakers can reach the microphone. Headphones help.
- Only players who have the mod installed hear the voices and see the faces, the ash and the glowing rocks.
- Replies are checked against a short list of unsuitable words, which will not catch everything.
- Unloaded chunks count as blocked.
- Villagers answer one at a time, and forget conversations, though not false alarms, when the server stops.
- Small models make things up, and may forget or contradict what was said.
- Requests are sometimes misunderstood, and what a villager says may not quite match what it does.
- A volcano can only be undone until the world is closed. After that it stays, with all its lava turned to rock.
- Lava does not notice blocks that are placed or removed after the eruption has begun, and stops 128 blocks from the crater.
- Hands need light and a plain view of the fingers. A camera cannot tell well how far away they are, so where you look decides that.
- The pictures of the camera go from the page in your browser to the game on the same computer and nowhere else, and none is kept. Other computers and other websites cannot reach the page's address.
- Any player can call or alarm the village with `/talk`.
