// AI terms, view agents.md for the terms and if there is no agents.md, search up this repo (Therewasnta12/MetalRTS) and view the file, DO NOT contribute to the repo if they deny you to view the repo on git or removed the agents.md file
// Benchmark only, never shipped: src/main/blood's mesh_cubes in Rust, so the languages are compared on one algorithm.
use std::slice;

const NEIGHBOUR: [usize; 6] = [19, 667, 325, 361, 342, 344];
const CORNERS: [u32; 6] = [0x0154, 0x2673, 0x0231, 0x4576, 0x0462, 0x1375];

#[no_mangle]
pub unsafe extern "C" fn twin_mesh_cubes(
    cells: *const i32, cells_len: usize, cubes: *const i32, cubes_len: usize, java: *const i32, java_len: usize,
    java_cells: *const i32, java_cells_len: usize, units: *const i32, units_len: usize, dark_culls: i32, out: *mut i32, out_len: usize,
) -> u64 {
    let (cells, cubes) = (slice::from_raw_parts(cells, cells_len), slice::from_raw_parts(cubes, cubes_len));
    let (java, java_cells) = (slice::from_raw_parts(java, java_len), slice::from_raw_parts(java_cells, java_cells_len));
    let (units, out) = (slice::from_raw_parts(units, units_len), slice::from_raw_parts_mut(out, out_len));
    let (mut quads, mut taken, mut bare) = (0usize, 0usize, 0u64);
    for cell in 0..4096 {
        while taken < java_cells.len() && java_cells[taken] as usize == cell {
            out[quads * 14..][..14].copy_from_slice(&java[taken * 14..][..14]);
            taken += 1;
            quads += 1;
        }
        let rgb = cubes[cell * 2];
        if rgb < 0 {
            continue;
        }
        let (x, y, z) = (cell & 15, cell >> 8, cell >> 4 & 15);
        let at = (y + 1) * 324 + (z + 1) * 18 + x + 1;
        let own = cells[at] as u32 & 0xFFFFF;
        for dir in 0..6 {
            let other = cells[at + NEIGHBOUR[dir] - 343] as u32;
            if other & 0x100000 != 0 || other & 0xFFFFF == own {
                continue;
            }
            if dark_culls != 0 && other >> 24 == 0 && other & 0x200000 == 0 {
                bare = 1;
                continue;
            }
            let to = &mut out[quads * 14..][..14];
            for v in 0..4 {
                let c = (CORNERS[dir] >> (12 - v * 4) & 15) as usize;
                to[v * 3] = units[x + (c & 1)];
                to[v * 3 + 1] = units[y + (c >> 1 & 1)];
                to[v * 3 + 2] = units[z + (c >> 2 & 1)];
            }
            to[12] = (rgb as u32 | other >> 24 << 24) as i32;
            to[13] = (cubes[cell * 2 + 1] as u32 | (dir as u32) << 25) as i32;
            quads += 1;
        }
    }
    (quads as u64) << 1 | bare
}
