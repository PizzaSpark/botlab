# BotLab

Script your own player in Java or Kotlin, and reload your scripts while the game runs.

A client-side Fabric mod for Minecraft Java Edition **26.3**. [Read the docs](https://botlab-docs.vercel.app)

## Features

- **Scripts that read top to bottom:** `walkTo`, `breakBlock`, `useOn`, `open` and `deposit` pause your script, not the
  game.
- **Reload without restarting:** scripts, and most of BotLab itself, load again in the running game. If the new version
  can't load, the old one keeps going.
- **No build tools:** `/bot new` makes a `.java` file in `botlab/bots`. BotLab compiles it in the game and names the line if
  there's a mistake.
- **Events and menus:** react to chat, damage, keys and block changes, read the sidebar, and click through menus.
- **Several scripts at once:** one plays while others watch.
- **Plays like a player:** normal keys, clicks and smooth camera turns. No flying, speed or seeing through walls.
- **A panel** with what the script is doing, its counts and the rate per hour. Every run is logged.
- **No ready-made bots:** you write the scripts, in Java. Kotlin works too, once built with the repository.
- **Made for AI agents too:** [AGENTS.md](AGENTS.md) shows a coding agent how to write a script, load it and test it in
  your running game.
- **Control from a terminal** when you run the game from this repository, with `botctl.py`.

## Two versions

| Version | On servers | Where |
| --- | --- | --- |
| **Modrinth** | Scripts only run if the server allows them. [How servers do that](https://botlab-docs.vercel.app/docs/servers) | [Releases](https://github.com/PizzaSpark/botlab/releases), and Modrinth once it's approved there |
| **GitHub** | Scripts run unless the server says no. Checking the rules is up to you | [Releases](https://github.com/PizzaSpark/botlab/releases) |

Everything else is the same. **Many servers ban automation.** Use the GitHub version on your own server, or where the owner
has said yes.

## Requirements

Fabric Loader 0.20.1+ and Fabric API. Scripts written in Kotlin also need Fabric Language Kotlin.

## Development

- `src/main`: the loader, which holds the hooks into Minecraft. Changes need a game restart.
- `src/runtime`: everything BotLab can do. Reloads while the game runs.
- `src/examples`: the example script. Yours can live elsewhere: put `bots=<folder>` in
  `scripts.local.properties`.

```
./gradlew runClient            # start the game
./gradlew reloadable           # compile what can be reloaded, then press F9 in the game
./gradlew scriptsJar           # your scripts as one jar, for botlab/bots in your game folder
./gradlew build                # the jar, in build/libs. Add -Pedition=github for the GitHub version
./gradlew runClientGameTest    # the in-game test
./gradlew runJar               # try the built jar in a normal game
./gradlew runServerJar         # try the built jar on a normal server
```

## License

MIT. The jar includes the [Eclipse Compiler for Java](https://github.com/eclipse-jdt/eclipse.jdt.core), under the
Eclipse Public License 2.0.
