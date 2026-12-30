//! Section meshes live here. Java says which changed; an upload chooses, orders and packs them.
use std::collections::HashMap;
use std::sync::{Arc, Mutex, MutexGuard};

const ROW: usize = 11; // ints per table row, as kSection in metalrt.mm

struct Mesh {
    positions: Vec<i32>, // 12 per quad
    data: Vec<i32>,      // 2 per quad
    lamps: Vec<f32>,     // 5 per lamp, section-local
    solid: i32,
    glass: i32,
    version: i32,
    origin: [i32; 2], // far tiles only: block x and z
}

impl Mesh {
    fn quads(&self) -> i64 {
        (self.data.len() / 2) as i64
    }
}

#[derive(Default)]
struct Entry {
    current: Option<Arc<Mesh>>,
    sent: Option<Arc<Mesh>>, // the shape the native side holds
}

type Id = (bool, i64); // far tile?, key

#[derive(Default)]
struct Store {
    meshes: HashMap<Id, Entry>,
    plan: Vec<(Id, Arc<Mesh>)>,
    centre: [i32; 3],
    min_y: i32,
    version: i32,
}

static STORE: Mutex<Option<Store>> = Mutex::new(None);

fn lock() -> MutexGuard<'static, Option<Store>> {
    STORE.lock().unwrap_or_else(|e| e.into_inner())
}

fn section(key: i64) -> [i32; 3] {
    [(key >> 42) as i32, (key << 44 >> 44) as i32, (key << 22 >> 42) as i32]
}

#[repr(C)]
pub struct Params {
    centre: [i32; 3],
    min_y: i32,
    radius: i32,
    far_blocks: i32,
    limit: i32,
    cap: i32,
    urgent: i32, // chunks around the player whose changes never wait
    view_first: i32,
    look: [f64; 2],
}

#[repr(C)]
#[derive(Default, Debug)]
pub struct Plan {
    quads: i64,
    sections: i64,
    fresh: i64, // quads whose corners have to be sent
    lamps: i64, // floats
    reach: f64,
    waiting: i64, // something was left for a later upload
}

fn plan(store: &mut Store, p: &Params) -> Plan {
    let [cx, _, cz] = p.centre;
    store.centre = p.centre;
    store.min_y = p.min_y;
    // (ring, behind, distance, key): the key settles ties, so the same scene always packs the same way
    let mut near: Vec<(i64, bool, i64, i64, Id)> = Vec::new();
    let mut far: Vec<(f64, i64, Id)> = Vec::new();
    for (&id, entry) in &store.meshes {
        let Some(mesh) = &entry.current else { continue };
        if id.0 {
            let d = |a: i32, b: i32| a as f64 - (b << 4) as f64;
            far.push((d(mesh.origin[0], cx).hypot(d(mesh.origin[1], cz)), id.1, id));
        } else if mesh.quads() > 0 {
            let at = section(id.1);
            let (x, z) = ((at[0] - cx) as i64, (at[2] - cz) as i64);
            let distance = x * x + z * z;
            let (ring, behind) = if p.view_first != 0 {
                (((distance as f64).sqrt()) as i64, x as f64 * p.look[0] + (z as f64) * p.look[1] < 0.0)
            } else {
                (0, false)
            };
            near.push((ring, behind, distance, id.1, id));
        }
    }
    near.sort_unstable();
    far.sort_unstable_by(|a, b| a.0.total_cmp(&b.0).then(a.1.cmp(&b.1)));

    let (limit, cap) = (p.limit as i64, p.cap as i64);
    let mut out = Plan { reach: p.radius as f64 * 16.0, ..Plan::default() };
    let (mut added, mut total) = (0i64, 0i64);
    let mut deferred = f64::MAX;
    let mut chosen: Vec<(Id, Arc<Mesh>)> = Vec::with_capacity(near.len() + far.len());
    let away = |x: i32, z: i32| ((x - cx) as f64).hypot((z - cz) as f64) * 16.0;
    for &(.., id) in &near {
        let entry = &store.meshes[&id];
        let Some(current) = &entry.current else { continue };
        let at = section(id.1);
        let mut mesh = current;
        if total + mesh.quads() > limit {
            out.reach = away(at[0], at[2]);
            break;
        }
        if entry.sent.as_ref().map_or(true, |s| s.version != current.version) {
            if added >= cap && (at[0] - cx).abs().max((at[2] - cz).abs()) > p.urgent {
                out.waiting = 1;
                match &entry.sent {
                    Some(old) if total + old.quads() <= limit => mesh = old,
                    _ => {
                        deferred = deferred.min(away(at[0], at[2])); // nothing to show meanwhile
                        continue;
                    }
                }
            } else {
                added += mesh.quads();
            }
        }
        total += mesh.quads();
        chosen.push((id, mesh.clone()));
    }
    let mut far_quads = 0i64;
    let mut far_used = false;
    for &(.., id) in &far {
        let entry = &store.meshes[&id];
        let Some(mesh) = &entry.current else { continue };
        if total + far_quads + mesh.quads() > limit {
            break;
        }
        if entry.sent.is_none() {
            if added >= cap {
                out.waiting = 1;
                continue;
            }
            added += mesh.quads();
        }
        far_quads += mesh.quads();
        far_used = true;
        if mesh.quads() > 0 {
            chosen.push((id, mesh.clone()));
        }
    }
    if far_used {
        out.reach = out.reach.max(p.far_blocks as f64);
    }
    out.reach = out.reach.min(deferred);
    out.quads = total + far_quads;
    out.sections = chosen.len() as i64;
    for (id, mesh) in &chosen {
        if store.meshes[id].sent.as_ref().map_or(true, |s| s.version != mesh.version) {
            out.fresh += mesh.quads();
        }
        out.lamps += mesh.lamps.len() as i64;
    }
    store.plan = chosen;
    out
}

/// Slices are sized from the Plan: `table` 11 per section, `quads` 2 per quad, `corners` 12 per fresh quad.
fn write(store: &mut Store, table: &mut [i32], quads: &mut [i32], corners: &mut [i32], lamps: &mut [f32]) {
    let chosen = std::mem::take(&mut store.plan);
    let [cx, cy, cz] = store.centre;
    let (mut first, mut corner, mut lamp) = (0usize, 0usize, 0usize);
    let mut next: HashMap<Id, Arc<Mesh>> = HashMap::with_capacity(chosen.len());
    for ((id, mesh), row) in chosen.into_iter().zip(table.chunks_exact_mut(ROW)) {
        let count = mesh.data.len() / 2;
        let at = section(id.1);
        let offset = if id.0 {
            [mesh.origin[0] - (cx << 4), store.min_y - (cy << 4), mesh.origin[1] - (cz << 4)]
        } else {
            [(at[0] - cx) << 4, (at[1] - cy) << 4, (at[2] - cz) << 4]
        };
        let fresh = store.meshes.get(&id).and_then(|e| e.sent.as_ref()).map_or(true, |s| s.version != mesh.version);
        // MetalRender's far keys can equal section keys; the top bit keeps them apart past the world border
        let key = if id.0 { id.1 ^ i64::MIN } else { id.1 };
        row.copy_from_slice(&[
            (key >> 32) as i32,
            key as i32,
            mesh.version,
            first as i32,
            count as i32,
            (offset[0] as f32).to_bits() as i32,
            (offset[1] as f32).to_bits() as i32,
            (offset[2] as f32).to_bits() as i32,
            mesh.solid,
            mesh.glass,
            if fresh { corner as i32 } else { -1 },
        ]);
        quads[first * 2..][..count * 2].copy_from_slice(&mesh.data);
        if fresh {
            corners[corner * 12..][..count * 12].copy_from_slice(&mesh.positions);
            corner += count;
        }
        for l in mesh.lamps.chunks_exact(5) {
            lamps[lamp..][..5].copy_from_slice(&[
                (at[0] << 4) as f32 + l[0],
                (at[1] << 4) as f32 + l[1],
                (at[2] << 4) as f32 + l[2],
                l[3],
                l[4],
            ]);
            lamp += 5;
        }
        first += count;
        next.insert(id, mesh);
    }
    store.meshes.retain(|id, entry| {
        entry.sent = next.remove(id);
        entry.current.is_some() || entry.sent.is_some()
    });
}

/// `keep`: a section whose shape is unchanged keeps its version. Returns whether anything changed.
fn put(store: &mut Store, id: Id, mut mesh: Mesh, real: bool) -> bool {
    let entry = store.meshes.entry(id).or_default();
    match &entry.current {
        Some(old) if !id.0 && old.solid == mesh.solid && old.glass == mesh.glass && old.positions == mesh.positions => {
            if old.data == mesh.data && same_bits(&old.lamps, &mesh.lamps) {
                return false;
            }
            mesh.version = old.version; // only light or colour changed: the structure can stay
        }
        _ if real => {
            store.version += 1;
            mesh.version = store.version;
        }
        _ => mesh.version = 0,
    }
    entry.current = Some(Arc::new(mesh));
    true
}

fn same_bits(a: &[f32], b: &[f32]) -> bool {
    a.len() == b.len() && a.iter().zip(b).all(|(x, y)| x.to_bits() == y.to_bits())
}

/// # Safety
/// `positions` holds `quads * 12` ints, `data` `quads * 2`, `lamps` `floats`, `origin` two ints.
#[no_mangle]
pub unsafe extern "C" fn metalrt_scene_put(
    far: bool,
    key: i64,
    positions: *const i32,
    data: *const i32,
    quads: usize,
    solid: i32,
    glass: i32,
    lamps: *const f32,
    floats: usize,
    origin: *const i32,
    real: bool,
) -> bool {
    let copy = |p: *const i32, n: usize| if n == 0 { Vec::new() } else { std::slice::from_raw_parts(p, n).to_vec() };
    let mesh = Mesh {
        positions: copy(positions, quads * 12),
        data: copy(data, quads * 2),
        lamps: if floats == 0 { Vec::new() } else { std::slice::from_raw_parts(lamps, floats).to_vec() },
        solid,
        glass,
        version: 0,
        origin: *(origin as *const [i32; 2]),
    };
    put(lock().get_or_insert_with(Store::default), (far, key), mesh, real)
}

/// What was sent stays known until the next upload.
#[no_mangle]
pub extern "C" fn metalrt_scene_remove(far: bool, key: i64) {
    if let Some(store) = lock().as_mut() {
        if let Some(entry) = store.meshes.get_mut(&(far, key)) {
            entry.current = None;
        }
    }
}

/// Versions keep counting: the native side may still hold structures named by the old ones.
#[no_mangle]
pub extern "C" fn metalrt_scene_clear() {
    if let Some(store) = lock().as_mut() {
        store.meshes.clear();
        store.plan.clear();
    }
}

/// # Safety
/// Both pointers are valid.
#[no_mangle]
pub unsafe extern "C" fn metalrt_scene_plan(params: *const Params, out: *mut Plan) {
    *out = plan(lock().get_or_insert_with(Store::default), &*params);
}

/// # Safety
/// The buffers are as large as the last Plan says, and do not overlap.
#[no_mangle]
pub unsafe extern "C" fn metalrt_scene_write(
    table: *mut i32,
    sections: usize,
    quads: *mut i32,
    count: usize,
    corners: *mut i32,
    fresh: usize,
    lamps: *mut f32,
    floats: usize,
) {
    unsafe fn slice<'a, T>(p: *mut T, n: usize) -> &'a mut [T] {
        if n == 0 { &mut [] } else { std::slice::from_raw_parts_mut(p, n) }
    }
    if let Some(store) = lock().as_mut() {
        write(store, slice(table, sections * ROW), slice(quads, count * 2), slice(corners, fresh * 12), slice(lamps, floats));
    }
}
