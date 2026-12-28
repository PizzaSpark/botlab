# BotLab for AI agents

BotLab is a client-side Fabric mod for Minecraft 26.3. It runs scripts ("bots") that play the user's own character, and
reloads them while the game runs. The mod is Java 25. Scripts are Java, or Kotlin if the player also installs Fabric
Language Kotlin.

Most requests are "write me a bot". You rarely need to change BotLab itself for that.

## Where things are

| Path | What | To apply a change |
| --- | --- | --- |
| `botlab/bots` in the game folder (`run/` here) | Plain `.java` scripts, compiled in the game | Reload, no Gradle |
| `src/examples/java`, `src/examples/kotlin` | Example scripts | Reload |
| The folder named by `bots=` in `scripts.local.properties` | The user's own scripts, `.java` and `.kt` (optional, never committed) | Reload |
| `src/runtime/java/dev/botlab` | Everything scripts can do. **`Game.java` is the script API** | Reload |
| `src/main/java/dev/botlab/loader` | The permanent hooks into Minecraft | Restart the game |
| `src/test`, `src/gametest` | Unit tests, and a test that plays a real world | |
| `src/testscripts` | Scripts only the game test loads. Check new `Game` methods here | |
| `docs/` | The docs site (Vite, TanStack Start, Fumadocs). It has its own `AGENTS.md` | |

## Write a script

Read `src/runtime/java/dev/botlab/Game.java` first: it's short, and every method says what it does. Then copy
`src/examples/java/examples/CollectBot.java`.

```java
package examples;

import java.util.List;

import dev.botlab.Bot;
import dev.botlab.Game;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

public class MinerBot implements Bot {        // started with "/bot start miner"
	@Override
	public void play(Game game) {
		while (true) {
			List<BlockPos> coal = game.findBlocks(16, state -> state.is(Blocks.COAL_ORE));
			if (coal.isEmpty()) throw game.fail("No coal nearby");
			game.setStatus("Mining");
			game.walkNear(coal.getFirst(), 3.5);
			if (!game.breakBlock(coal.getFirst())) throw game.fail("Something is in the way");
			game.stats.add("Coal");
		}
	}
}
```

Rules that aren't obvious from the code:

- **Every loop must pause**, with `tick()`, `waitTicks()`, `waitFor()` or any method marked "Waits". The game stands still
  while a script thinks, and a script that runs for 5 seconds without pausing is stopped.
- **Reading Minecraft directly is fine.** `game.mc`, `game.getPlayer()` and `game.getLevel()` are Minecraft's own objects.
- **Changing something directly needs `game.onGame(() -> ...)`**, such as opening a screen. Scripts
  run on their own thread, and those actions only work on the game's.
- **Look things up again after a pause.** A block or item may be gone by then.
- **Don't catch `BotStopped`**, or `RuntimeException` around a pause. It's how a script is stopped. Clean up in `finally`.
- **Events run at the script's next pause**, on its own thread: `onChat`, `onDamage`, `onKey`, `onBlockChange`. Set them up
  once, before the loop. They may wait and may fail the script.
- **Use `throw game.fail("...")`** when the script can't go on. The player sees the message.
- Classes must be public, with a public constructor without parameters. Names must be unique.
- On a server, the default build only starts a script if the server allows it. Test in the lab world.
- Don't start threads.
- **Only one script can use the controls** (walking, aiming, clicking, keys, items). Others can run beside it, but only
  watch, chat and count.

Minecraft 26.x isn't obfuscated, so names in the game's jar are the real ones. **Look names up instead of guessing**: much
has been renamed since the versions you may know. `./gradlew genSources` writes readable sources.

## Compile, load and check

Needs Java 25.

```sh
./gradlew reloadable           # compile scripts and src/runtime
./gradlew test                 # unit tests, no game needed
./gradlew runClientGameTest    # plays a real world, about a minute. BOTLAB_TEST=files runs one part
./gradlew build                # the jar, in build/libs
```

The game test also starts a real local server, but only if the user has agreed to the
[Minecraft EULA](https://aka.ms/MinecraftEULA) by putting `eula=true` in `scripts.local.properties`. Ask them; don't agree
for them. Without it, the log says that part was skipped.

You can drive a running game yourself. Start it with `./gradlew runClient` in the background, and wait until
`python botctl.py status` answers. Then:

```sh
python botctl.py lab                    # open the flat practice world
python botctl.py command "give @s dirt" # set things up (singleplayer only)
python botctl.py reload                 # load what you compiled; says so if it failed
python botctl.py start miner
python botctl.py status                 # what it's doing, its counts, or why it ended
python botctl.py screenshot             # prints the picture's path: look at it
python botctl.py stop
```

- Errors with their full trace are in `run/logs/latest.log`.
- Every run adds a line to `run/botlab/runs.jsonl`: how long it ran, its counts, and why it ended.
- Check a bot against the game, not against its own counts. For example, ask with `command "data get block ..."` and read
  the answer in the log.

## Changing BotLab itself

- Prefer `src/runtime`. Keep `src/main` small, since changing it needs a restart.
- BotLab must work without Kotlin installed. Never use Kotlin outside `src/examples/kotlin`. `./gradlew runJar` starts the
  built jar without it; add `-PwithKotlin` to install it.
- New methods for scripts go in `Game.java`, with a comment that starts with "Waits." if they pause. Add them to
  `docs/content/docs/api.mdx` too.
- BotLab plays like a person: real keys, clicks and camera turns. Don't add flying, speed, fake positions, seeing through
  walls, or ways around a server's anti-cheat.
- There are two versions. The default, for Modrinth, must never run scripts on a server that hasn't allowed them, and has
  no setting to skip that. `-Pedition=github` builds the one for GitHub releases, which runs unless the server says no.
  Keep that the only difference. The check is in `ClientPermission` and `ServerPermission`,
  in `src/main` so that reloadable code can't replace it. Don't add another way around it.
- Ready-made bots don't belong here, only the small examples.
