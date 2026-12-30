# Experimental Blood backend

Rust is the default. Blood is opt-in (the Blood settings tab, or the flag below), and meshes plain cubes and far terrain faces and splits quads; everything else stays in Java and Rust
(lamp selection included). Metal rendering is unchanged.

## Toolchain

Blood **0.0.25** exactly, from https://github.com/anomalyco/blood/releases (`blood-0.0.25-macos-arm64.tar.gz`,
SHA-256 `d480f13c805a11a829297fd5dcc9cb0cef71fbcbbacae87725dd3edaabdbe566`). Unpack it to
`~/.blood/toolchains/v0.0.25/`, or point `BLOOD` at the compiler.

## Use

    ./gradlew build -Pmetalrt.blood                                  # puts libmetalrt_blood.dylib in the jar
    ./gradlew runClient -Pmetalrt.blood -Pmetalrt.backend=blood      # development run
    -Dmetalrt.backend=blood                                          # JVM argument for an installed jar built as above

The log names the backend at startup (`CPU backend: ...`). If Blood cannot load or traps, an error is logged and the
session continues on the Rust path as `rust (blood failed: ...)`. Without the property nothing Blood is loaded.

## Test

    ./gradlew checkBlood -Pmetalrt.blood            # against Rust and Java, traps, threads
    ./gradlew checkBlood -Pmetalrt.blood -Pbench    # also timings (needs rustc)
    ./gradlew runClientGameTest -Pmetalrt.blood -Pmetalrt.backend=blood -Pmetalrt.verify   # in game, both ways

`METALRT_PROFILE=1` times `cpu.mesher.gather`, `.kernel`, `.split`, `.section` and `.total`.

Blood is pre-release; check its `LICENSE` and `THIRD-PARTY-NOTICES.md` before distributing a jar that contains it.
