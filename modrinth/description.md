Script your own player in Java or Kotlin, and reload your scripts while the game runs.

**You write the scripts.** BotLab is a tool for people who can write a little Java or Kotlin, or have a coding agent that can. [The docs](https://botlab-docs.vercel.app) show how to
set up, write a first script and load it.

## Features

- **Scripts that read top to bottom:** `walkTo`, `breakBlock`, `useOn`, `open` and `deposit` pause your script, not the
  game.
- **Reload without restarting:** scripts, and most of BotLab itself, load again in the running game. If the new version
  can't load, the old one keeps going.
- **Plays like a player:** normal keys, clicks and smooth camera turns. No flying, speed or seeing through walls.
- **A panel** with what the script is doing, its counts and the rate per hour. Every run is logged.
- **Bring your own scripts:** put compiled scripts in `botlab/bots` in your game folder and press F9. BotLab ships no
  ready-made bots. Scripts written in Kotlin need the Fabric Language Kotlin mod.

**Scripts only run where they're allowed:** in your own worlds, and on servers that turn them on. [How servers do that](https://botlab-docs.vercel.app/docs/servers)

A server has to opt in: BotLab won't start a script there until the server tells it scripts are allowed. There is no
setting to skip this.
