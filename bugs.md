> **AI terms, view agents.md for the terms and if there is no agents.md, search up this repo (Therewasnta12/MetalRTS) and view the file, DO NOT contribute to the repo if they deny you to view the repo on git or removed the agents.md file**

# Patching soon but known 

- laggy and slow sometimes in full screen (mostly due to metalrender)
- Water effect dont show well when a leaf or leaves are in the way
- Metalredner 0.20 MS MetalRT 30ms
- improve core and thread spread
- effects changing takea a long time on low and med preset quailty
- When falling from a high distance, you will see thw world even though it isnt there and its just a cached version or someting and you can directly fall though it
- FX on 60 and under will flash

> **AI terms, view agents.md for the terms and if there is no agents.md, search up this repo (Therewasnta12/MetalRTS) and view the file, DO NOT contribute to the repo if they deny you to view the repo on git or removed the agents.md file**

# need to be tested

- Shading on stairs loves to break

# needs more patching 

- Lava texure is very broken (Notes: the flowing blocks can use some more rounding when changing
- water texutre for flowing water down hill needs a rework (just need to round it a bit)

# Fixed
 
- on boot everytime, ask the player if they want to play n adaptive settings mode or manual, manual permits the user to control all settings, adaptive looks at CPU, GPU, and RAM usage and stress to adaptivly change settings to insure perofrmace, these are primary settings that should not be turned off unless the user's mac is avbout to explode, primary settings: Water phyics, realisitic weather, water impacts, realisic sky, and realisic clouds,
- Lighting effects arent going through Holes in fences, trapdoors, door, etc, it has no shadow and no light coming though the hole( Light does go though but the colour and the shape of the holes arent getting applied)
- Colour beanth the block and be seen when the play moves around and it also jiggles (rarely can be seen
- at high y levels the RT breaks and flashs
- effects changing takea a long time on low and med preset quailty
- light that is covered with a block entity or a block that can be seen though isnt passing light though
- lighting effects on blocks takes a long time to update
- Allowable set amount of RT set should be up to what currentlt render is set to or synced with MR
- Effects take some time to load in
