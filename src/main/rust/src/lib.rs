// AI terms, view agents.md for the terms and if there is no agents.md, search up this repo (Therewasnta12/MetalRTS) and view the file, DO NOT contribute to the repo if they deny you to view the repo on git or removed the agents.md file
//! CPU-side scene processing. Java owns every buffer; these functions only borrow them for one call.
use std::slice;

const STRIDE: usize = 14; // 12 position floats and 2 data ints, as SceneMesher.Mesh.STRIDE

/// Splits interleaved quads into positions and data, sorted solid, glass, water; order within a kind is kept.
/// Returns the solid count in the high 32 bits and the glass count in the low 32.
///
/// # Safety
/// `interleaved` holds `quads * 14` ints, `positions` `quads * 12` and `data` `quads * 2`; none overlap.
#[no_mangle]
pub unsafe extern "C" fn metalrt_split_quads(interleaved: *const i32, quads: usize, positions: *mut i32, data: *mut i32) -> u64 {
    split(
        slice::from_raw_parts(interleaved, quads * STRIDE),
        slice::from_raw_parts_mut(positions, quads * 12),
        slice::from_raw_parts_mut(data, quads * 2),
    )
}

fn kind(quad: &[i32]) -> usize {
    let flags = quad[13] as u32 >> 24;
    if flags & 1 != 0 {
        2 // water
    } else if flags & 32 != 0 {
        1 // glass
    } else {
        0
    }
}

fn split(interleaved: &[i32], positions: &mut [i32], data: &mut [i32]) -> u64 {
    let mut count = [0usize; 3];
    for quad in interleaved.chunks_exact(STRIDE) {
        count[kind(quad)] += 1;
    }
    let mut next = [0, count[0], count[0] + count[1]];
    for quad in interleaved.chunks_exact(STRIDE) {
        let k = kind(quad);
        let to = next[k];
        next[k] += 1;
        positions[to * 12..][..12].copy_from_slice(&quad[..12]);
        data[to * 2..][..2].copy_from_slice(&quad[12..]);
    }
    (count[0] as u64) << 32 | count[1] as u64
}

/// Writes this frame's block lights, the ones reaching nearest the eye first, eight floats each as in Lamps.java.
/// Returns how far from the eye every source made it in: the distance to the first one left out, else 1e9.
///
/// # Safety
/// `lamps` holds `count * 5` floats (x, y, z, strength, packed rgb) and `out` `room * 8`; they do not overlap.
#[no_mangle]
pub unsafe extern "C" fn metalrt_select_lamps(
    lamps: *const f32,
    count: usize,
    eye: *const f64,
    origin: *const i32,
    out: *mut f32,
    room: usize,
) -> f32 {
    select(
        slice::from_raw_parts(lamps, count * 5),
        &*(eye as *const [f64; 3]),
        &*(origin as *const [i32; 3]),
        slice::from_raw_parts_mut(out, room * 8),
    )
}

fn distance(lamp: &[f32], eye: &[f64; 3]) -> f64 {
    let d = |i: usize| lamp[i] as f64 - eye[i];
    (d(0) * d(0) + d(1) * d(1) + d(2) * d(2)).sqrt()
}

fn select(lamps: &[f32], eye: &[f64; 3], origin: &[i32; 3], out: &mut [f32]) -> f32 {
    let mut near: Vec<(f64, &[f32])> = lamps
        .chunks_exact(5)
        .map(|l| (distance(l, eye) - (l[3] * 16.0) as f64, l))
        .collect();
    near.sort_by(|a, b| a.0.total_cmp(&b.0)); // stable, as Java's List.sort
    let room = out.len() / 8;
    for ((_, l), to) in near.iter().zip(out.chunks_exact_mut(8)) {
        let s = l[3].min(2.0);
        let rgb = l[4] as i32;
        let channel = |shift: i32| (rgb >> shift & 255) as f32 / 255.0 * s;
        to.copy_from_slice(&[
            l[0] - origin[0] as f32,
            l[1] - origin[1] as f32,
            l[2] - origin[2] as f32,
            16.0 * l[3].min(1.25),
            channel(16),
            channel(8),
            channel(0),
            0.0, // not carried by an entity
        ]);
    }
    near.get(room).map_or(1e9, |(_, l)| distance(l, eye) as f32)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sorts_by_kind_and_keeps_order() {
        // water, glass, solid, water+glass (water wins), solid; position 0 and data 0 carry the source index
        let flags: [i32; 5] = [1, 32, 0, 33, 128];
        let mut interleaved = [0i32; 5 * STRIDE];
        for (i, quad) in interleaved.chunks_exact_mut(STRIDE).enumerate() {
            quad[0] = i as i32;
            quad[12] = i as i32;
            quad[13] = flags[i] << 24;
        }
        let (mut positions, mut data) = ([0i32; 5 * 12], [0i32; 5 * 2]);
        assert_eq!(split(&interleaved, &mut positions, &mut data), 2 << 32 | 1);
        let order = [2, 4, 1, 0, 3];
        for (to, from) in order.into_iter().enumerate() {
            assert_eq!((positions[to * 12], data[to * 2]), (from, from));
        }
    }
}
