# Nick Roller

A [Prism](https://github.com/MonsterMilo/prism) plugin that rolls random Hypixel nicks for you and
claims one that passes your filters.

It asks Hypixel for a random name (`/nick help setrandom`) every couple of seconds, reads the name
from the book Hypixel opens, and checks it against your filters. When one matches, it asks you
first (Claim / Skip buttons in chat) or claims it right away (`/nick actuallyset`).

You need a rank that can use `/nick` on Hypixel (MVP++ or YouTube), and you have to be in a lobby.

## Install

1. Prism 0.50.0 or newer.
2. Download `nick-roller.jar` from the [latest release](https://github.com/MonsterMilo/nick-roller/releases/latest)
   and put it in Prism's plugins folder (or add it from the Prism app).
3. Turn it on in Prism's menu (plugins you add by hand start off).

## Use

| Command | What it does |
|---|---|
| `/nickroll` | Starts rolling, or stops it |
| `/nickroll stop` | Stops rolling |
| `/nickroll status` | Rolls so far, the last name and which filters are on |
| `/nickroll test <name>` | Says whether a name would be claimed, and why |
| `/nickroll history` | The names you claimed |
| `/nickroll claim`, `/nickroll skip` | The same as the Claim and Skip buttons |

It stops when it claims a name, when you change server or disconnect, after its roll limit, after
three rolls in a row with no book, after five books in a row with no name in them, or after Hypixel
asks it to slow down three times in a row or five times in one run (it waits longer after each). What a nameless book said goes
in Prism's log and `/nickroll status`. A name waiting for Claim or Skip waits until you click one (changing
server or disconnecting drops it).

## Settings

**Rolling**

- Ask first (on): asks before claiming, with Claim and Skip buttons
- Seconds between rolls (2)
- Rolls before stopping (500)
- Hide the book (on): hides Hypixel's book and its "Please wait" lines while rolling

**Filters** (a name passes when any filter that's on matches it, and none of the Never words is in it)

- Legacy nicks (on): names on [the legacy list](src/main/resources/legacy-nicks.txt)
- Claim legacy right away (on): legacy nicks skip Ask first
- Tripled vowel (on): a capital first letter and one vowel 3+ times in a row, like Jooob
- 4-letter names, 5-letter names (off)
- Contains, Starts with, Ends with: words, comma separated
- Never contains: words, comma separated; a name with one is skipped even if a filter matched

## Legacy nicks list

[`src/main/resources/legacy-nicks.txt`](src/main/resources/legacy-nicks.txt): one name per line,
`#` starts a note, case doesn't matter. Add names there and make a new release.

## Build

```sh
mkdir -p libs
curl -fsSL -o libs/prism-api.jar https://github.com/MonsterMilo/prism/releases/download/v0.50.0/prism-api.jar
gradle build      # runs the self test, makes build/libs/nick-roller.jar
```

`tests/fake-game.sh /path/to/prism` runs the plugin in Prism's stand-in game on Linux (rolls, the
book, Claim and Skip, a claim, a server change, failed rolls), using a Prism checkout.

## License

MIT
