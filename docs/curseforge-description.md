# Create Oddities

A modular companion for Create: small fixes, careful tweaks, and the occasional new machine.

Create Oddities is an addon collection for Create and its addons. It focuses on practical improvements, compatibility and optional extensions that feel at home in Create's systems. Features are organized so that optional integrations only activate when the relevant addon is installed; Create remains the only required dependency.

## Design

- **Create is the only hard requirement.** Other mod integrations are optional and stay inactive when their addon is absent.
- **Modular by default.** Fixes, tweaks and content are kept separate so they can evolve independently.
- **Safe for existing worlds.** Registry entries are not removed at runtime, and disabling an optional module does not delete existing blocks or items.
- **Client and server aware.** Features are implemented on the side where they are needed, with optional server-side controls where appropriate.
- **No generative AI at runtime.** AI assistance may be used during development, but never during gameplay.

## Requirements

| | |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.228 or newer |
| Java | 21 |
| Create | 6.0.10 or newer |
| Other Create addons | Optional |
| Side | Client + Server |

## Configuration

Some modules provide their own config options in the standard NeoForge `config/` directory. Available options may change between releases; see the Changelog and release files for the current set. Features without a config option are always enabled.

## Compatibility

Optional integrations detect their target mods at runtime and fail safe when those mods are missing or unsupported. If an optional mod is removed, existing world content is left intact.

## Notes

- Create Oddities is under active development; behavior and compatibility may change between releases.
- Review the Changelog before updating, especially for optional-mod integrations.
- Bug reports are most useful with the Minecraft, NeoForge, Create and addon versions included.

## Links

- Source: https://github.com/Gustav-800/create-oddities
- Issues: https://github.com/Gustav-800/create-oddities/issues
- Releases: https://github.com/Gustav-800/create-oddities/releases
- License: MIT

Development note: parts of the code and documentation were drafted with AI assistance, then reviewed, tested and edited by the author. The mod does not use generative AI at runtime.
