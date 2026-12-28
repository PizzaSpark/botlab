Script your own player in Java or Kotlin, and reload your scripts while the game runs.

**You write the scripts.** BotLab is a tool for people who can write a little Java or Kotlin, or have a coding agent that can. [The docs](https://botlab-docs.vercel.app) show how to
set up, write a first script and load it.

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

**Scripts only run where they're allowed:** in your own worlds, and on servers that turn them on. [How servers do that](https://botlab-docs.vercel.app/docs/servers)

A server has to opt in: BotLab won't start a script there until the server tells it scripts are allowed. There is no
setting to skip this.

Includes the [Eclipse Compiler for Java](https://github.com/eclipse-jdt/eclipse.jdt.core), under the Eclipse Public License 2.0.
