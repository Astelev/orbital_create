В версии 1.1.22 DH сохраняет сетку с собственными отсчётами рельефа, если все готовые дочерние сетки состоят из копий родительских данных.

В версии 1.1.17 DH сохраняет уже видимые сетки, пока готовится новая детализация, если прежние сетки покрывают весь участок.

В версии 1.1.19 Cruising заранее загружает детальные сетки по ходу движения, чтобы DH успевал переключаться на них при сближении.

В версии 1.1.16 грубые LOD заполняют пробелы, сохраняя данные и стадию генерации уже просчитанных колонок.

Обновление 1.1.15 возвращает [приоритет грубого покрытия при быстром полёте в очереди DH 3.5](docs/distant-horizons-flight.md).

Обновление 1.1.14: [быстрый поиск поверхности Tectonic в Distant Horizons 3.5](docs/tectonic-dh-caveless.md).

Обновление 1.1.13: [ожидание фоновой очереди обновлений DH без активного опроса](docs/dh-chunk-update-idle.md).

Диагностическая сборка [записывает в JFR смену видимых сеток DH](docs/generation-diagnostics.md).

Обновление 1.1.11: [Distant Horizons 3.5.0, штатная генерация и сохранение приоритетов покрытия](docs/distant-horizons-350.md).

Обновление 1.1.10: [поддержка Distant Horizons 3.4.1](docs/distant-horizons-341.md).

# Aeronautics: Cruising Speed

1.1.9: explicit gray palettes and absolute fallback heights for Around Planet lunar biomes. In integrated worlds, the Moon’s pure height field supplies exact fallback elevations without generating or loading chunks; remote clients retain palette estimates. Unsampled lunar cells use neutral gray instead of the configured terrestrial fallback color.

1.1.8: height-flight tickets, passenger protection, DH adaptation and fallback sampling now support Around Planet’s Moon surface (`around_planet:moon`). Orbital cells remain exempt through Around Planet’s adapter.

A standalone NeoForge mod for fast travel and distant terrain in Minecraft 1.21.1.
Mod ID: `cruising`. Development target: **NeoForge 21.1.256**, Java 21.

With **Distant Horizons 3.5.0**, Cruising Speed fills missing terrain with a cheap,
biome-colored surface. Static biome-height estimates, optional smoothing and
closed boundary skirts provide a rough silhouette until real LODs are ready.
Ordinary biome fallback does not run the terrain generator to predict surface height. The supported Around Planet Moon generator is a height-field exception: its direct height query is chunk-free. Ready DH and
Minecraft terrain takes over through a world-space ownership mask and depth.

During fast travel in singleplayer, Cruising prioritizes coarse surface coverage
in the native DH 3.5 queue at any altitude. Spare capacity can refine nearby LODs
in flight. After slowing down, normal distance priorities resume. Ready terrain
keeps its existing detail. The camera controls work without Sable, Create or Aeronautics.

**Sable 2.0.6** additionally enables the existing server/client high-altitude
ship optimization with temporary air chunks. Connected sublevels, including swivel
bearing assemblies, share passenger protection and use their lowest hull for
altitude eligibility. Occupied high assemblies now survive native holding-column
retirement when temporary terrain unloads, without pinning those terrain chunks.
[Unload fix and diagnostics](docs/occupied-holding-unload-116.md). Assemblies descending faster than 40 blocks/s resume real player chunks and native
terrain tickets immediately, even above the altitude threshold. Slower descent
remains eligible. The threshold is configurable; see
[the descent speed limit](docs/descent-speed-117.md). Create, Aeronautics, AeroWorks and
AeroUtils are not required. The mod registers no blocks, items or creative tabs.

## Configuration

Open **Mods → Cruising Speed → Config**. English and Russian labels are provided.
The client file is `config/cruising-client.toml`, section `distantHorizonsFlight`:

| Setting | Default | Meaning |
| --- | --- | --- |
| `enabled` | `true` | Master switch for client DH integration and the biome surface |
| `modifyDistantHorizonsBehavior` | `true` | Allow detail changes, motion-pause bypass and queue priority changes |
| `adaptAboveY` | `356` | Activate DH flight adaptations above this camera Y, independently of Sable |
| `fastSpeed` | `20.0` | Camera speed in blocks/s for surface priority at any altitude |
| `coarseDetail` | `4` | Preferred cell exponent, 4 gives a 16-block sampling interval where supported |
| `quietSeconds` | `5` | Seconds below the speed threshold before ordinary priorities resume |
| `refineSeconds` | `10` | Step interval for the opt-in legacy scheduler only |
| `fallbackPlane` | `true` | Show the independent biome-based distant surface |
| `smoothFallbackTerrain` | `true` | Smooth height transitions; disabling retains closed stepped cells |
| `fallbackBiomeHeights` | `true` | Use static biome-height estimates; disabling gives a flat surface |
| `fallbackBiomeColors` | `true` | Sample biome colors in singleplayer |
| `fallbackBrightness` | `0.55` | Surface brightness before world lighting |
| `nearbyGenerationPriority` | `true` | Prefer nearby generation tasks |
| `forwardGenerationPriority` | `true` | Add camera-travel weight to distance |

The existing detail, refinement delays, neutral color/height and diagnostics
settings remain available. To retain vanilla DH behavior but keep the biome
surface, set `modifyDistantHorizonsBehavior=false`. To disable the surface,
set `fallbackPlane=false`. No Distant Horizons configuration file is overwritten.

The separate server file `cruising-server.toml`, section `highAltitudeFlight`,
controls Sable temporary-chunk optimization (`enabled`, `minAltitude`). It is
stored in the world's `serverconfig` directory, independently of client options.

## Installation and migration

Replace the previous AeroSpace JAR with the new Cruising Speed JAR. Do not install
both versions together. The old template example block, item and creative tab
are removed. This is a new mod namespace; old `aerospace-client.toml` settings
are not imported automatically. If needed, copy their values into the new file
before launch; missing new settings receive their defaults.

The visual module can be installed client-side. On remote servers without the
world seed it cannot independently sample biomes, so unknown surface cells stay
neutral. Sable temporary-chunk optimization requires the mod on both server and
client; its optional channel is checked before suppressing real player tickets.
Fake simulation players do not need a network channel.

See [DH behavior and rendering](docs/distant-horizons-flight.md) and
[Sable flight support](docs/high-altitude-flight.md) for scope and limitations.

## Development

```sh
./gradlew build
./gradlew runGameTestServer
```

The regular build produces `build/libs/cruising-1.1.22.jar`. Use `./gradlew -PgenerationDiagnostics jar` to build `build/libs/cruising-1.1.22-diagnostic.jar`.
Optional runtime checks:

```sh
./gradlew -PdhJar=/absolute/path/DistantHorizons-3.5.0-1.21.1.jar runClient
./gradlew -PintegrationRuntime -PdhJar=/absolute/path/DistantHorizons-3.5.0-1.21.1.jar runClient
```

`integrationRuntime` adds the pinned Sable/Create/Aeronautics test dependencies;
they are not bundled in the mod. Development smoke-test code is not in the JAR.

Cruising 1.1.0 переносит прогрессивную генерацию DH из around_planet: грубое
покрытие 8 → 4 → 2 → 1 без снижения детализации уже готовых LOD. Настройки
`dhProgressive` находятся в `config/cruising-common.toml`. При совместном
использовании обновите around_planet до 0.10.1, чтобы исключить двойную очередь.

Диагностическая версия 1.1.1: [тест этапов генерации чанков](docs/chunk-generation-profile.md).
Замеры включены по умолчанию; строки `[CRUISING-GEN-PROFILE]` показывают
фазы DH, CPU рабочих потоков, освещение, чтение чанков и преобразование в LOD.

1.1.2-diagnostic сохраняет качество готовых LOD, но возвращает ограничение
новой подробной генерации при быстром высотном полёте. `[CRUISING-FLIGHT]`
показывает условия высотного режима и реальные/пропущенные билеты земли.

1.1.3-diagnostic исправляет отключение высотного режима при управлении посохом
или его фиксации: мировой конец управляющего шарнира больше не считается
неизвестным физическим телом. [Причина и проверки](docs/flight-world-frame-113.md).

1.1.4-diagnostic исправляет остановку грубого покрытия при 128 отложенных
уточнениях и очищает потерявшие потребителей ожидающие стадии.
[Устройство очереди и ограничения](docs/dh-preview-reserve-114.md).
