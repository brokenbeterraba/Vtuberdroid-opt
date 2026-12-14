use std::{
    ffi::{CStr, c_char, c_void},
    io::{self, Cursor, Read},
    fs,
    collections::{BTreeMap, HashSet, hash_map::DefaultHasher},
    hash::{Hash, Hasher},
    path::{Path, PathBuf},
    ptr::NonNull,
    sync::{
        Mutex,
        MutexGuard,
        Once,
        atomic::{fence, AtomicBool, AtomicU32, AtomicU64, Ordering},
    },
    thread,
    time::{Duration, Instant, SystemTime},
};

use image::{ImageFormat, imageops::FilterType};
use log::{error, info, warn};
use mocari::{
    Breath, EyeBlink, ExpressionPlayer, LipSync, ModelAnimator, MotionManager, MotionPlayer, MotionPriority,
    assets::{AssetSource, load_model_runtime_from_source},
    core::Matrix44,
    json::Physics3,
    expression::load_expression,
    motion::load_motion,
    render::wgpu::{WgpuLive2dRenderer, WgpuModelRenderer, WgpuTexture, preferred_surface_format},
};

static ENGINE_SESSION: AtomicU64 = AtomicU64::new(0);
static PANIC_HOOK: Once = Once::new();
static SURFACE_WIDTH: AtomicU32 = AtomicU32::new(220);
static SURFACE_HEIGHT: AtomicU32 = AtomicU32::new(260);
static LIP_SYNC_LEVEL_BITS: AtomicU32 = AtomicU32::new(0.0f32.to_bits());
static LIP_SYNC_ACTIVE: AtomicBool = AtomicBool::new(false);
// Java serializes writers through faceTrackingLock. The odd/even sequence
// makes the render thread read a complete FaceTrack frame instead of mixing
// new eye values with the previous head pose during a JNI update.
static FACE_TRACK_SEQUENCE: AtomicU32 = AtomicU32::new(0);
static FACE_TRACKING_ACTIVE: AtomicBool = AtomicBool::new(false);
static FACE_YAW_BITS: AtomicU32 = AtomicU32::new(0.0f32.to_bits());
static FACE_PITCH_BITS: AtomicU32 = AtomicU32::new(0.0f32.to_bits());
static FACE_ROLL_BITS: AtomicU32 = AtomicU32::new(0.0f32.to_bits());
static FACE_LEFT_EYE_BITS: AtomicU32 = AtomicU32::new(1.0f32.to_bits());
static FACE_RIGHT_EYE_BITS: AtomicU32 = AtomicU32::new(1.0f32.to_bits());
static FACE_MOUTH_BITS: AtomicU32 = AtomicU32::new(0.0f32.to_bits());
static FACE_GAZE_X_BITS: AtomicU32 = AtomicU32::new(0.0f32.to_bits());
static FACE_GAZE_Y_BITS: AtomicU32 = AtomicU32::new(0.0f32.to_bits());
static FACE_MOUTH_FORM_BITS: AtomicU32 = AtomicU32::new(0.0f32.to_bits());
static FACE_BROW_LEFT_BITS: AtomicU32 = AtomicU32::new(0.0f32.to_bits());
static FACE_BROW_RIGHT_BITS: AtomicU32 = AtomicU32::new(0.0f32.to_bits());
static FACE_EYE_SQUINT_LEFT_BITS: AtomicU32 = AtomicU32::new(0.0f32.to_bits());
static FACE_EYE_SQUINT_RIGHT_BITS: AtomicU32 = AtomicU32::new(0.0f32.to_bits());
static FACE_CHEEK_PUFF_BITS: AtomicU32 = AtomicU32::new(0.0f32.to_bits());
static FACE_SMOOTHING_BITS: AtomicU32 = AtomicU32::new(0.65f32.to_bits());
static TEXTURE_SIDE: AtomicU32 = AtomicU32::new(2048);
static TEXTURE_BUDGET_MB: AtomicU32 = AtomicU32::new(128);
static RENDER_FPS: AtomicU32 = AtomicU32::new(30);
static PHYSICS_FPS: AtomicU32 = AtomicU32::new(30);

const FACE_CHANNEL_COUNT: usize = 14;
/// Names accepted on the left side of a `vtuberdroid-map.txt` line. The order
/// matches the internal face channel order used by the render loop.
const FACE_CHANNEL_NAMES: [&str; FACE_CHANNEL_COUNT] = [
    "head_yaw", "head_pitch", "head_roll", "gaze_x", "gaze_y",
    "eye_left_open", "eye_right_open", "mouth_open", "mouth_form",
    "brow_left", "brow_right", "eye_smile_left", "eye_smile_right", "cheek",
];

// Per channel: [positive gain, negative gain, dead zone (fraction of full scale), invert flag].
// Defaults are the identity transform, so behavior is unchanged until tuned.
// Inline const creates a distinct set of atomics for every channel; atomics
// are intentionally not Copy and must never be shared between channel slots.
static CHANNEL_TUNING: [[AtomicU32; 4]; FACE_CHANNEL_COUNT] = [const {
    [
        AtomicU32::new(1.0f32.to_bits()),
        AtomicU32::new(1.0f32.to_bits()),
        AtomicU32::new(0.0f32.to_bits()),
        AtomicU32::new(0.0f32.to_bits()),
    ]
}; FACE_CHANNEL_COUNT];

// User overrides of part opacity / parameter values, keyed by Cubism id. They
// are re-resolved to indices whenever OVERRIDE_GENERATION changes.
static PART_OVERRIDES: Mutex<BTreeMap<String, f32>> = Mutex::new(BTreeMap::new());
static PARAMETER_OVERRIDES: Mutex<BTreeMap<String, f32>> = Mutex::new(BTreeMap::new());
static OVERRIDE_GENERATION: AtomicU64 = AtomicU64::new(1);
static OVERRIDES_DIRTY: AtomicBool = AtomicBool::new(false);
static STATE_DIR: Mutex<Option<PathBuf>> = Mutex::new(None);

enum EngineCommand {
    PlayExpression(PathBuf),
    PlayMotion(PathBuf),
    StopExpressions,
    StopMotions,
    SetVariant { path: PathBuf, enabled: bool },
    SetPartVisibility { id: String, visible: bool },
}
static ENGINE_COMMANDS: Mutex<Vec<EngineCommand>> = Mutex::new(Vec::new());
static MODEL_CACHE_DIR: Mutex<Option<PathBuf>> = Mutex::new(None);

const MAX_SOURCE_TEXTURE_SIDE: u32 = 4096;
const MAX_TOTAL_TEXTURE_BYTES: u64 = 100 * 1024 * 1024;
const MAX_FRAME_DELTA: f32 = 0.1;
const MAX_PHYSICS_STEPS_PER_RENDER_FRAME: u32 = 6;

fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(|poisoned| poisoned.into_inner())
}

struct MobileAssets {
    decode_lock: Mutex<()>,
    decoded_budget: Mutex<u64>,
    budget_exceeded: AtomicBool,
    max_texture_side: u32,
    decoded_budget_limit: u64,
    cache_dir: Option<PathBuf>,
}

impl MobileAssets {
    fn new(max_texture_side: u32, memory_budget_mb: u32, cache_dir: Option<PathBuf>) -> Self {
        Self {
            decode_lock: Mutex::new(()),
            decoded_budget: Mutex::new(0),
            budget_exceeded: AtomicBool::new(false),
            max_texture_side: max_texture_side.clamp(128, 4096),
            decoded_budget_limit: u64::from(memory_budget_mb.clamp(8, 256)) * 1024 * 1024,
            cache_dir,
        }
    }

    fn budget_exceeded(&self) -> bool {
        self.budget_exceeded.load(Ordering::Relaxed)
    }

    fn reserve_decoded_budget(&self, width: u32, height: u32) -> io::Result<()> {
        let decoded_bytes = u64::from(width).saturating_mul(u64::from(height)).saturating_mul(4);
        let mut budget = self.decoded_budget.lock()
            .map_err(|_| io::Error::other("texture budget lock poisoned"))?;
        *budget = budget.saturating_add(decoded_bytes);
        if *budget > self.decoded_budget_limit {
            self.budget_exceeded.store(true, Ordering::Relaxed);
            return Err(io::Error::new(
                io::ErrorKind::InvalidData,
                format!("model textures exceed {} MiB decoded budget", self.decoded_budget_limit / (1024 * 1024)),
            ));
        }
        Ok(())
    }

    /// Cache key derived from the source path, size, modification time and the
    /// target side. It never reads the source contents, so a cache lookup is cheap.
    fn cache_path_for(&self, path: &Path) -> Option<PathBuf> {
        let directory = self.cache_dir.as_ref()?;
        let metadata = fs::metadata(path).ok()?;
        let modified = metadata.modified().ok()?
            .duration_since(SystemTime::UNIX_EPOCH).ok()?;
        let mut hasher = DefaultHasher::new();
        path.hash(&mut hasher);
        metadata.len().hash(&mut hasher);
        modified.as_nanos().hash(&mut hasher);
        self.max_texture_side.hash(&mut hasher);
        Some(directory.join("vtuberdroid-textures-v2")
            .join(format!("{:016x}.png", hasher.finish())))
    }

    /// Returns a previously resized texture without reading the original PNG.
    fn read_cached_resize(&self, path: &Path) -> Option<Vec<u8>> {
        let (width, height) = png_file_dimensions(path)?;
        if width == 0 || height == 0
            || width > MAX_SOURCE_TEXTURE_SIDE || height > MAX_SOURCE_TEXTURE_SIDE
            || width.max(height) <= self.max_texture_side {
            return None;
        }
        let cache_path = self.cache_path_for(path)?;
        let cached = fs::read(&cache_path).ok()?;
        let (cached_width, cached_height) = png_dimensions(&cached)?;
        if cached_width == 0 || cached_height == 0
            || cached_width.max(cached_height) > self.max_texture_side {
            return None;
        }
        let _serial = self.decode_lock.lock().ok()?;
        self.reserve_decoded_budget(cached_width, cached_height).ok()?;
        touch_cache_file(&cache_path);
        info!("[assets] resized texture cache hit (source not read): {}", path.display());
        Some(cached)
    }

    fn resize_png(&self, path: &Path, bytes: Vec<u8>) -> io::Result<Vec<u8>> {
        let (width, height) = png_dimensions(&bytes)
            .ok_or_else(|| io::Error::new(io::ErrorKind::InvalidData, "invalid PNG header"))?;
        if width == 0 || height == 0 || width > MAX_SOURCE_TEXTURE_SIDE || height > MAX_SOURCE_TEXTURE_SIDE {
            return Err(io::Error::new(
                io::ErrorKind::InvalidData,
                format!("texture {} has unsupported dimensions {}x{}", path.display(), width, height),
            ));
        }

        let _serial = self.decode_lock.lock()
            .map_err(|_| io::Error::other("texture decode lock poisoned"))?;
        let largest = width.max(height);

        // Only resized images are cached. The key includes the source path, size,
        // modification time and target side, so replacing a texture or changing
        // quality automatically produces a different entry.
        let cache_path = if largest > self.max_texture_side {
            self.cache_path_for(path)
        } else {
            None
        };

        if let Some(cache_path) = cache_path.as_ref() {
            if let Ok(cached) = fs::read(cache_path) {
                if let Some((cached_width, cached_height)) = png_dimensions(&cached) {
                    if cached_width > 0 && cached_height > 0
                            && cached_width.max(cached_height) <= self.max_texture_side {
                        self.reserve_decoded_budget(cached_width, cached_height)?;
                        touch_cache_file(cache_path);
                        info!("[assets] resized texture cache hit: {}", path.display());
                        return Ok(cached);
                    }
                }
            }
        }

        let output = if largest > self.max_texture_side {
            let image = image::load_from_memory_with_format(&bytes, ImageFormat::Png)
                .map_err(|e| io::Error::new(io::ErrorKind::InvalidData, e.to_string()))?;
            let resized = image.resize(
                self.max_texture_side,
                self.max_texture_side,
                FilterType::Triangle,
            );
            let mut output = Cursor::new(Vec::new());
            resized.write_to(&mut output, ImageFormat::Png)
                .map_err(|e| io::Error::new(io::ErrorKind::InvalidData, e.to_string()))?;
            output.into_inner()
        } else {
            bytes
        };

        let (output_width, output_height) = png_dimensions(&output)
            .ok_or_else(|| io::Error::new(io::ErrorKind::InvalidData, "resized PNG header is invalid"))?;
        self.reserve_decoded_budget(output_width, output_height)?;

        if let Some(cache_path) = cache_path {
            if let Some(parent) = cache_path.parent() {
                if fs::create_dir_all(parent).is_ok() {
                    let temporary = cache_path.with_extension(format!("png.tmp-{}", std::process::id()));
                    if fs::write(&temporary, &output).is_ok() {
                        if fs::rename(&temporary, &cache_path).is_err() {
                            let _ = fs::remove_file(&temporary);
                        } else {
                            trim_resized_texture_cache(parent);
                            info!("[assets] wrote resized texture cache: {}", path.display());
                        }
                    }
                }
            }
        }

        Ok(output)
    }
}

fn png_dimensions(bytes: &[u8]) -> Option<(u32, u32)> {
    if bytes.len() < 24 || bytes.get(0..8) != Some(b"\x89PNG\r\n\x1a\n") {
        return None;
    }
    Some((
        u32::from_be_bytes(bytes.get(16..20)?.try_into().ok()?),
        u32::from_be_bytes(bytes.get(20..24)?.try_into().ok()?),
    ))
}

/// Reads only the first 24 bytes of a PNG file to learn its dimensions.
fn png_file_dimensions(path: &Path) -> Option<(u32, u32)> {
    let mut header = [0_u8; 24];
    let mut file = fs::File::open(path).ok()?;
    file.read_exact(&mut header).ok()?;
    png_dimensions(&header)
}

/// Marks a cache file as recently used so trimming removes the oldest first.
fn touch_cache_file(path: &Path) {
    if let Ok(file) = fs::OpenOptions::new().write(true).open(path) {
        let _ = file.set_modified(SystemTime::now());
    }
}

fn trim_resized_texture_cache(directory: &Path) {
    const MAX_CACHE_BYTES: u64 = 256 * 1024 * 1024;
    const TARGET_CACHE_BYTES: u64 = 192 * 1024 * 1024;
    let Ok(entries) = fs::read_dir(directory) else { return; };
    let mut files = Vec::new();
    let mut total = 0_u64;
    for entry in entries.flatten() {
        let path = entry.path();
        if !path.is_file() { continue; }
        let Ok(metadata) = entry.metadata() else { continue; };
        let size = metadata.len();
        total = total.saturating_add(size);
        files.push((metadata.modified().unwrap_or(SystemTime::UNIX_EPOCH), size, path));
    }
    if total <= MAX_CACHE_BYTES { return; }
    files.sort_by_key(|entry| entry.0);
    for (_, size, path) in files {
        if total <= TARGET_CACHE_BYTES { break; }
        if fs::remove_file(path).is_ok() { total = total.saturating_sub(size); }
    }
}

impl AssetSource for MobileAssets {
    fn read(&self, path: &Path) -> io::Result<Vec<u8>> {
        let is_png = path.extension().and_then(|extension| extension.to_str())
            .is_some_and(|extension| extension.eq_ignore_ascii_case("png"));
        if is_png {
            if let Some(cached) = self.read_cached_resize(path) {
                return Ok(cached);
            }
        }
        let bytes = std::fs::read(path)?;
        if is_png { self.resize_png(path, bytes) } else { Ok(bytes) }
    }
}

struct ExtraTarget {
    channel: usize,
    parameter_index: usize,
    gain: f32,
    offset: f32,
}

#[derive(Clone, Copy)]
struct FaceTrackingSnapshot {
    // Even seqlock version. The renderer uses this to distinguish a newly
    // validated FaceTrack result from another render of the same held sample.
    sequence: u32,
    active: bool,
    targets: [f32; 14],
    smoothing: f32,
}

fn read_face_tracking_snapshot() -> FaceTrackingSnapshot {
    loop {
        let sequence_before = FACE_TRACK_SEQUENCE.load(Ordering::Acquire);
        if sequence_before & 1 != 0 {
            std::hint::spin_loop();
            continue;
        }

        let snapshot = FaceTrackingSnapshot {
            sequence: sequence_before,
            active: FACE_TRACKING_ACTIVE.load(Ordering::Relaxed),
            targets: [
                f32::from_bits(FACE_YAW_BITS.load(Ordering::Relaxed)),
                f32::from_bits(FACE_PITCH_BITS.load(Ordering::Relaxed)),
                f32::from_bits(FACE_ROLL_BITS.load(Ordering::Relaxed)),
                f32::from_bits(FACE_GAZE_X_BITS.load(Ordering::Relaxed)),
                f32::from_bits(FACE_GAZE_Y_BITS.load(Ordering::Relaxed)),
                f32::from_bits(FACE_LEFT_EYE_BITS.load(Ordering::Relaxed)),
                f32::from_bits(FACE_RIGHT_EYE_BITS.load(Ordering::Relaxed)),
                f32::from_bits(FACE_MOUTH_BITS.load(Ordering::Relaxed)),
                f32::from_bits(FACE_MOUTH_FORM_BITS.load(Ordering::Relaxed)),
                f32::from_bits(FACE_BROW_LEFT_BITS.load(Ordering::Relaxed)),
                f32::from_bits(FACE_BROW_RIGHT_BITS.load(Ordering::Relaxed)),
                f32::from_bits(FACE_EYE_SQUINT_LEFT_BITS.load(Ordering::Relaxed)),
                f32::from_bits(FACE_EYE_SQUINT_RIGHT_BITS.load(Ordering::Relaxed)),
                f32::from_bits(FACE_CHEEK_PUFF_BITS.load(Ordering::Relaxed)),
            ],
            smoothing: f32::from_bits(FACE_SMOOTHING_BITS.load(Ordering::Relaxed)),
        };
        // Keep all payload reads before the final version check.
        fence(Ordering::Acquire);
        let sequence_after = FACE_TRACK_SEQUENCE.load(Ordering::Relaxed);
        if sequence_before == sequence_after {
            return snapshot;
        }
    }
}

struct LoadedAvatar {
    model_dir: PathBuf,
    model_key: String,
    runtime: mocari::ModelRuntime,
    animator: ModelAnimator,
    variants: Vec<(PathBuf, ExpressionPlayer)>,
    hidden_parts: HashSet<String>,
    textures: Vec<WgpuTexture>,
    renderer: WgpuModelRenderer,
    transform: Matrix44,
    face_parameter_indices: [Option<usize>; 14],
    extra_targets: Vec<ExtraTarget>,
    body_parameter_indices: [Option<usize>; 3],
    body_spring: [f32; 3],
    body_velocity: [f32; 3],
    model_physics_loaded: bool,
    override_generation: u64,
    part_overrides: Vec<(usize, f32)>,
    parameter_overrides: Vec<(usize, f32)>,
}

struct Engine {
    _instance: wgpu::Instance,
    _adapter: wgpu::Adapter,
    device: wgpu::Device,
    queue: wgpu::Queue,
    surface: wgpu::Surface<'static>,
    config: wgpu::SurfaceConfiguration,
    avatar: LoadedAvatar,
    last_frame: Instant,
    smoothed_face: [f32; 14],
    previous_face_target: [f32; 14],
    face_derivative: [f32; 14],
    last_face_sample_sequence: Option<u32>,
    last_face_sample_at: Instant,
    physics_accumulator: f32,
    overrides_saved_at: Instant,
}

impl Engine {
    async fn new(
        window_ptr: *mut c_void,
        width: u32,
        height: u32,
        model_path: &Path,
    ) -> Result<Self, String> {
        if window_ptr.is_null() {
            return Err("Android surface pointer is null".into());
        }

        let instance = wgpu::Instance::new(wgpu::InstanceDescriptor {
            backends: wgpu::Backends::GL,
            flags: wgpu::InstanceFlags::default(),
            memory_budget_thresholds: wgpu::MemoryBudgetThresholds::default(),
            backend_options: wgpu::BackendOptions::default(),
            display: None,
        });

        let pointer = NonNull::new(window_ptr)
            .ok_or_else(|| "Android ANativeWindow is null".to_string())?;
        let raw_window = raw_window_handle::RawWindowHandle::AndroidNdk(
            raw_window_handle::AndroidNdkWindowHandle::new(pointer),
        );
        let raw_display = raw_window_handle::RawDisplayHandle::Android(
            raw_window_handle::AndroidDisplayHandle::new(),
        );
        let surface = unsafe {
            instance.create_surface_unsafe(wgpu::SurfaceTargetUnsafe::RawHandle {
                raw_display_handle: Some(raw_display),
                raw_window_handle: raw_window,
            })
        }.map_err(|e| format!("surface creation failed: {e}"))?;

        let adapter = instance.request_adapter(&wgpu::RequestAdapterOptions {
            power_preference: wgpu::PowerPreference::LowPower,
            force_fallback_adapter: false,
            compatible_surface: Some(&surface),
            apply_limit_buckets: false,
        }).await.map_err(|e| format!("OpenGL ES adapter unavailable: {e}"))?;

        let adapter_info = adapter.get_info();
        info!("[engine] selected graphics backend={:?}, device={}, driver={}, driver_info={}",
            adapter_info.backend, adapter_info.name, adapter_info.driver, adapter_info.driver_info);

        let (device, queue) = adapter.request_device(&wgpu::DeviceDescriptor {
            label: Some("VtuberDroid low-memory renderer"),
            required_features: wgpu::Features::empty(),
            required_limits: wgpu::Limits {
                max_texture_dimension_1d: 4096,
                max_texture_dimension_2d: 4096,
                ..wgpu::Limits::downlevel_defaults()
            },
            memory_hints: wgpu::MemoryHints::default(),
            trace: wgpu::Trace::Off,
            experimental_features: wgpu::ExperimentalFeatures::disabled(),
        }).await.map_err(|e| format!("GPU device creation failed: {e}"))?;

        device.on_uncaptured_error(std::sync::Arc::new(|error| {
            error!("[engine] uncaptured GPU error: {error}");
        }));

        let caps = surface.get_capabilities(&adapter);
        let format = preferred_surface_format(&caps.formats)
            .or_else(|| caps.formats.first().copied())
            .ok_or_else(|| "surface exposes no supported color format".to_string())?;

        let alpha_mode = [
            wgpu::CompositeAlphaMode::PreMultiplied,
            wgpu::CompositeAlphaMode::PostMultiplied,
            wgpu::CompositeAlphaMode::Inherit,
        ].into_iter().find(|mode| caps.alpha_modes.contains(mode))
            .or_else(|| caps.alpha_modes.first().copied())
            .unwrap_or(wgpu::CompositeAlphaMode::Opaque);

        if alpha_mode == wgpu::CompositeAlphaMode::Opaque {
            warn!("[engine] Android surface only exposes opaque alpha; transparent composition may be unavailable");
        }

        let config = wgpu::SurfaceConfiguration {
            usage: wgpu::TextureUsages::RENDER_ATTACHMENT,
            format,
            width: width.max(1),
            height: height.max(1),
            present_mode: wgpu::PresentMode::Fifo,
            desired_maximum_frame_latency: 2,
            alpha_mode,
            color_space: wgpu::SurfaceColorSpace::Srgb,
            view_formats: vec![],
        };
        surface.configure(&device, &config);

        let texture_factory = WgpuLive2dRenderer::new(&device, format);
        let avatar = Self::load_avatar(
            &device,
            &queue,
            &texture_factory,
            format,
            config.width,
            config.height,
            model_path,
        )?;

        info!("[engine] surface capabilities: formats={:?}, alpha_modes={:?}, present_modes={:?}",
            caps.formats, caps.alpha_modes, caps.present_modes);
        info!(
            "[engine] OpenGL ES renderer ready: {}x{}, {:?}, alpha={:?}",
            config.width, config.height, format, alpha_mode
        );

        Ok(Self {
            _instance: instance,
            _adapter: adapter,
            device,
            queue,
            surface,
            config,
            avatar,
            last_frame: Instant::now(),
            smoothed_face: [0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0],
            previous_face_target: [0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0],
            face_derivative: [0.0; 14],
            last_face_sample_sequence: None,
            last_face_sample_at: Instant::now(),
            physics_accumulator: 0.0,
            overrides_saved_at: Instant::now(),
        })
    }

    fn load_avatar(
        device: &wgpu::Device,
        queue: &wgpu::Queue,
        texture_factory: &WgpuLive2dRenderer,
        format: wgpu::TextureFormat,
        width: u32,
        height: u32,
        model_path: &Path,
    ) -> Result<LoadedAvatar, String> {
        let cache_dir = MODEL_CACHE_DIR.lock().ok().and_then(|directory| directory.clone());
        if let Some(directory) = cache_dir.as_ref() {
            // The v1 cache was keyed by a hash of the whole PNG; v2 replaces it.
            let _ = fs::remove_dir_all(directory.join("vtuberdroid-textures-v1"));
        }
        let budget_mb = TEXTURE_BUDGET_MB.load(Ordering::Relaxed);
        let mut side = TEXTURE_SIDE.load(Ordering::Relaxed).clamp(128, 4096);
        let mut source = MobileAssets::new(side, budget_mb, cache_dir.clone());
        // If the decoded textures do not fit the memory budget, retry with a
        // smaller texture side instead of failing to show the avatar at all.
        let loaded = loop {
            match load_model_runtime_from_source(model_path, &source) {
                Ok(loaded) => break loaded,
                Err(error) => {
                    if source.budget_exceeded() && side > 256 {
                        side = (side / 2).max(256);
                        warn!("[engine] texture budget exceeded; retrying with max texture side {side}px");
                        source = MobileAssets::new(side, budget_mb, cache_dir.clone());
                        continue;
                    }
                    return Err(format!("model load failed: {error}"));
                }
            }
        };
        let model_dir = loaded.model_dir().map(Path::to_path_buf)
            .or_else(|| model_path.parent().map(Path::to_path_buf))
            .ok_or_else(|| "model path has no parent directory".to_string())?;

        let mut runtime = loaded.runtime().clone();
        let mut model_physics_loaded = false;
        if let Some(physics_file) = runtime.model().physics() {
            let physics_path = model_dir.join(physics_file);
            match fs::read_to_string(&physics_path)
                .map_err(|error| format!("could not read physics file: {error}"))
                .and_then(|source| Physics3::from_json_str(&source)
                    .map_err(|error| format!("invalid physics3.json: {error}"))) {
                Ok(physics) => {
                    runtime.set_physics(physics);
                    model_physics_loaded = true;
                    info!("[engine] Cubism physics loaded: {}", physics_path.display());
                }
                Err(error) => warn!("[engine] Cubism physics disabled: {error}"),
            }
        } else {
            info!("[engine] model has no physics3.json; using face/head parameters only");
        }

        // Publish the model's parts and parameters for the Android controls
        // screen and restore the user's saved overrides for this model.
        let model_key = compute_model_key(model_path);
        load_saved_overrides(&model_key);
        write_model_info(&runtime, model_path, &model_key);

        let textures = loaded.textures().iter().map(|texture| {
            texture_factory.create_rgba8_texture(
                device,
                queue,
                texture.width(),
                texture.height(),
                texture.rgba(),
            ).map_err(|e| format!("GPU texture upload failed: {e}"))
        }).collect::<Result<Vec<_>, _>>()?;
        drop(loaded);

        // model3.json lists toggleable expressions, not a guaranteed neutral default.
        // Keep the manager empty until the user explicitly selects an expression.

        let mut animator = ModelAnimator {
            motions: MotionManager::new(),
            expressions: mocari::ExpressionManager::new(),
            eye_blink: Some(EyeBlink::default()),
            breath: Some(Breath::default()),
            look_at: None,
            lip_sync: Some(LipSync::default()),
        };

        // Start the first idle motion when the model provides one.
        if let Some((_, references)) = runtime.model().motions().iter()
            .find(|(group, motions)| group.eq_ignore_ascii_case("idle") && !motions.is_empty())
            .or_else(|| runtime.model().motions().iter().find(|(_, motions)| !motions.is_empty()))
        {
            if let Some(reference) = references.first() {
                if let Ok(motion) = load_motion(model_dir.join(reference.file())) {
                    // Respect the motion3.json Loop flag instead of forcing every
                    // model's first idle/fallback motion into an endless loop.
                    let mut player = MotionPlayer::new(motion);
                    player.apply_reference(reference);
                    let _ = animator.motions.play(player, MotionPriority::Idle);
                }
            }
        }

        // WgpuModelRenderer handles drawable order, clipping masks, inverted masks,
        // offscreen groups, and advanced blend modes.
        let renderer = WgpuModelRenderer::new(device, &runtime, format, width.max(1), height.max(1))
            .map_err(|e| format!("Live2D renderer initialization failed: {e}"))?;
        // Resolve standard Cubism parameter IDs once; the hot render loop uses
        // cached integer indices instead of repeated string lookups.
        let face_parameter_ids = [
            "ParamAngleX", "ParamAngleY", "ParamAngleZ",
            "ParamEyeBallX", "ParamEyeBallY",
            "ParamEyeLOpen", "ParamEyeROpen", "ParamMouthOpenY",
            "ParamMouthForm", "ParamBrowLY", "ParamBrowRY",
            "ParamEyeLSmile", "ParamEyeRSmile", "ParamCheek",
        ];
        // Preserve the Cubism standard IDs as first choice, but accept common
        // artist naming variants when a model does not use the standard spelling.
        let face_parameter_aliases: [&[&str]; 14] = [
            &["ParamAngleX", "AngleX", "HeadAngleX", "ParamHeadAngleX", "ParamHeadX", "HeadX"],
            &["ParamAngleY", "AngleY", "HeadAngleY", "ParamHeadAngleY", "ParamHeadY", "HeadY"],
            &["ParamAngleZ", "AngleZ", "HeadAngleZ", "ParamHeadAngleZ", "ParamHeadZ", "HeadZ", "HeadRoll"],
            &["ParamEyeBallX", "EyeBallX", "EyeX", "ParamEyeX"],
            &["ParamEyeBallY", "EyeBallY", "EyeY", "ParamEyeY"],
            &["ParamEyeLOpen", "EyeLOpen", "EyeLeftOpen", "ParamEyeLeftOpen", "LeftEyeOpen", "EyeOpenLeft", "ParamEyeOpenL"],
            &["ParamEyeROpen", "EyeROpen", "EyeRightOpen", "ParamEyeRightOpen", "RightEyeOpen", "EyeOpenRight", "ParamEyeOpenR"],
            &["ParamMouthOpenY", "MouthOpenY", "MouthOpen", "ParamMouthOpen"],
            &["ParamMouthForm", "MouthForm"],
            &["ParamBrowLY", "BrowLY", "BrowLeftY"],
            &["ParamBrowRY", "BrowRY", "BrowRightY"],
            &["ParamEyeLSmile", "EyeLSmile", "EyeLeftSmile"],
            &["ParamEyeRSmile", "EyeRSmile", "EyeRightSmile"],
            &["ParamCheek", "Cheek", "CheekPuff"],
        ];
        let mut face_parameter_indices = face_parameter_aliases
            .map(|aliases| resolve_parameter_index(runtime.parameter_ids(), aliases));
        info!("[ModelDiagnostics] model={} parameter_count={} parameters={}",
            model_path.display(), runtime.parameter_ids().len(), runtime.parameter_ids().join(", "));
        info!("[ModelDiagnostics] physics3={} expressions={} motion_groups={}",
            model_physics_loaded, runtime.model().expressions().len(), runtime.model().motions().len());
        let body_parameter_ids = ["ParamBodyAngleX", "ParamBodyAngleY", "ParamBodyAngleZ"];
        let body_parameter_aliases: [&[&str]; 3] = [
            &["ParamBodyAngleX", "BodyAngleX"],
            &["ParamBodyAngleY", "BodyAngleY"],
            &["ParamBodyAngleZ", "BodyAngleZ"],
        ];
        let body_parameter_indices = body_parameter_aliases
            .map(|aliases| resolve_parameter_index(runtime.parameter_ids(), aliases));
        for (id, index) in body_parameter_ids.iter().zip(body_parameter_indices.iter()) {
            match index {
                Some(position) => info!("[Physics] Generic body inertia mapped {} to parameter {}", id, position),
                None => info!("[Physics] Model has no {}; generic body inertia will skip this axis", id),
            }
        }
        let mapped_face_parameters = face_parameter_indices.iter().filter(|index| index.is_some()).count();
        let missing_face_parameters = face_parameter_ids.iter()
            .zip(face_parameter_indices.iter())
            .filter_map(|(id, index)| if index.is_none() { Some(*id) } else { None })
            .collect::<Vec<_>>();
        let missing_summary = if missing_face_parameters.is_empty() {
            String::from("none")
        } else {
            missing_face_parameters.join(", ")
        };
        info!("[FaceTrack] Cubism face mapping: {}/{} channels mapped; unavailable={}",
            mapped_face_parameters, face_parameter_ids.len(), missing_summary);
        let mut extra_targets = Vec::new();
        let map_path = model_dir.join("vtuberdroid-map.txt");
        if let Ok(text) = fs::read_to_string(&map_path) {
            let mut replaced = [false; FACE_CHANNEL_COUNT];
            for entry in parse_face_map(&text) {
                let aliases = [entry.parameter.as_str()];
                match resolve_parameter_index(runtime.parameter_ids(), &aliases) {
                    Some(parameter_index) => {
                        if !replaced[entry.channel] {
                            face_parameter_indices[entry.channel] = None;
                            replaced[entry.channel] = true;
                        }
                        info!("[FaceTrack] custom map: {} -> {} (gain {}, offset {})",
                            FACE_CHANNEL_NAMES[entry.channel], entry.parameter, entry.gain, entry.offset);
                        extra_targets.push(ExtraTarget { channel: entry.channel, parameter_index, gain: entry.gain, offset: entry.offset });
                    }
                    None => warn!("[FaceTrack] custom map ignored: model has no parameter {}", entry.parameter),
                }
            }
        }
        let transform = fit_model_matrix(runtime.meshes(), width.max(1), height.max(1))
            .ok_or_else(|| "model contains no drawable geometry".to_string())?;

        // Ensure the runtime has valid initial meshes before the first render.
        runtime.update_meshes().ok_or_else(|| "model mesh initialization failed".to_string())?;

        Ok(LoadedAvatar {
            model_dir,
            model_key,
            runtime,
            animator,
            variants: Vec::new(),
            hidden_parts: HashSet::new(),
            textures,
            renderer,
            transform,
            face_parameter_indices,
            extra_targets,
            body_parameter_indices,
            body_spring: [0.0; 3],
            body_velocity: [0.0; 3],
            model_physics_loaded,
            override_generation: 0,
            part_overrides: Vec::new(),
            parameter_overrides: Vec::new(),
        })
    }

    fn resize(&mut self, width: u32, height: u32) {
        if width == 0 || height == 0
            || (self.config.width == width && self.config.height == height) {
            return;
        }
        self.config.width = width;
        self.config.height = height;
        self.surface.configure(&self.device, &self.config);
        if let Err(error) = self.avatar.renderer.resize(&self.device, width, height) {
            warn!("[engine] renderer resize failed: {error}");
        }
        if let Some(transform) = fit_model_matrix(
            self.avatar.runtime.meshes(),
            width,
            height,
        ) {
            self.avatar.transform = transform;
        }
    }

    fn process_pending_commands(&mut self) {
        let commands = match ENGINE_COMMANDS.lock() {
            Ok(mut pending) => std::mem::take(&mut *pending),
            Err(poisoned) => {
                warn!("[engine] command queue lock was poisoned; recovering pending commands");
                std::mem::take(&mut *poisoned.into_inner())
            }
        };
        if commands.is_empty() { return; }

        let model_root = match self.avatar.model_dir.canonicalize() {
            Ok(path) => path,
            Err(error) => {
                warn!("[engine] cannot resolve model directory for animation commands: {error}");
                return;
            }
        };

        for command in commands {
            match command {
                EngineCommand::StopExpressions => self.avatar.animator.expressions.stop_all(),
                EngineCommand::StopMotions => self.avatar.animator.motions.stop_all(),
                EngineCommand::SetPartVisibility { id, visible } => {
                    if self.avatar.runtime.part_index(&id).is_none() {
                        warn!("[engine] rejected unknown Cubism part id: {}", id);
                        continue;
                    }
                    if visible {
                        self.avatar.hidden_parts.remove(&id);
                        info!("[engine] restored Cubism part visibility: {}", id);
                    } else {
                        self.avatar.hidden_parts.insert(id.clone());
                        info!("[engine] hidden Cubism part: {}", id);
                    }
                }
                EngineCommand::SetVariant { path: requested, enabled } => {
                    let path = match requested.canonicalize() {
                        Ok(path) if path.starts_with(&model_root) => path,
                        Ok(_) => {
                            warn!("[engine] rejected variant path outside the active model folder");
                            continue;
                        }
                        Err(error) => {
                            warn!("[engine] variant file cannot be opened: {error}");
                            continue;
                        }
                    };
                    let is_expression_asset = path.file_name()
                        .and_then(|name| name.to_str())
                        .map(|name| name.to_ascii_lowercase().ends_with(".exp3.json"))
                        .unwrap_or(false);
                    if !is_expression_asset {
                        warn!("[engine] rejected variant: expected .exp3.json: {}", path.display());
                        continue;
                    }
                    if !enabled {
                        self.avatar.variants.retain(|(active_path, _)| active_path != &path);
                        info!("[engine] disabled model variant: {}", path.display());
                        continue;
                    }
                    if self.avatar.variants.iter().any(|(active_path, _)| active_path == &path) {
                        continue;
                    }
                    match load_expression(&path) {
                        Ok(expression) => {
                            // Wardrobe/accessory layers must remain fully applied while
                            // facial expressions continue to use their exclusive manager.
                            let mut player = ExpressionPlayer::new(expression);
                            let fade_in = player.expression().resolved_fade_in_time();
                            player.tick(fade_in);
                            self.avatar.variants.push((path.clone(), player));
                            info!("[engine] enabled persistent model variant: {}", path.display());
                        }
                        Err(error) => warn!("[engine] variant load failed {}: {error}", path.display()),
                    }
                }
                EngineCommand::PlayExpression(requested) => {
                    let path = match requested.canonicalize() {
                        Ok(path) if path.starts_with(&model_root) => path,
                        Ok(_) => {
                            warn!("[engine] rejected expression path outside the active model folder");
                            continue;
                        }
                        Err(error) => {
                            warn!("[engine] expression file cannot be opened: {error}");
                            continue;
                        }
                    };
                    let declared = self.avatar.runtime.model().expressions().iter().any(|reference| {
                        model_root.join(reference.file()).canonicalize().ok().as_deref()
                            == Some(path.as_path())
                    });
                    let standalone_live2d_expression = path.file_name()
                        .and_then(|name| name.to_str())
                        .map(|name| name.to_ascii_lowercase().ends_with(".exp3.json"))
                        .unwrap_or(false);
                    if !declared && !standalone_live2d_expression {
                        warn!("[engine] rejected expression: it is neither declared by model3.json nor a standalone .exp3.json: {}", path.display());
                        continue;
                    }
                    match load_expression(&path) {
                        Ok(expression) => {
                            info!("[engine] playing expression: {}", path.display());
                            self.avatar.animator.expressions.play(expression);
                        }
                        Err(error) => warn!("[engine] expression load failed {}: {error}", path.display()),
                    }
                }
                EngineCommand::PlayMotion(requested) => {
                    let path = match requested.canonicalize() {
                        Ok(path) if path.starts_with(&model_root) => path,
                        Ok(_) => {
                            warn!("[engine] rejected motion path outside the active model folder");
                            continue;
                        }
                        Err(error) => {
                            warn!("[engine] motion file cannot be opened: {error}");
                            continue;
                        }
                    };
                    let reference = self.avatar.runtime.model().motions().iter()
                        .flat_map(|(_, references)| references.iter())
                        .find(|reference| {
                            model_root.join(reference.file()).canonicalize().ok().as_deref()
                                == Some(path.as_path())
                        });
                    let Some(reference) = reference else {
                        warn!("[engine] rejected motion not declared by the active model3.json: {}", path.display());
                        continue;
                    };
                    match load_motion(&path) {
                        Ok(motion) => {
                            let mut player = MotionPlayer::new(motion);
                            player.apply_reference(reference);
                            if self.avatar.animator.motions.play(player, MotionPriority::Normal).is_some() {
                                info!("[engine] playing motion: {}", path.display());
                            } else {
                                warn!("[engine] motion was rejected by the active priority: {}", path.display());
                            }
                        }
                        Err(error) => warn!("[engine] motion load failed {}: {error}", path.display()),
                    }
                }
            }
        }
    }

    /// Re-resolves user overrides to parameter/part indices when they changed and
    /// persists them (at most once per second) for the active model.
    fn sync_overrides(&mut self) {
        let generation = OVERRIDE_GENERATION.load(Ordering::Acquire);
        if generation != self.avatar.override_generation {
            self.avatar.override_generation = generation;
            let (parts, parameters) = {
                let runtime = &self.avatar.runtime;
                let parts = lock(&PART_OVERRIDES).iter()
                    .filter_map(|(id, value)| runtime.part_index(id).map(|index| (index, *value)))
                    .collect::<Vec<_>>();
                let parameters = lock(&PARAMETER_OVERRIDES).iter()
                    .filter_map(|(id, value)| runtime.parameter_index(id).map(|index| (index, *value)))
                    .collect::<Vec<_>>();
                (parts, parameters)
            };
            self.avatar.part_overrides = parts;
            self.avatar.parameter_overrides = parameters;
        }
        if OVERRIDES_DIRTY.load(Ordering::Relaxed)
                && self.overrides_saved_at.elapsed() >= Duration::from_secs(1) {
            OVERRIDES_DIRTY.store(false, Ordering::Relaxed);
            self.overrides_saved_at = Instant::now();
            save_overrides(&self.avatar.model_key);
        }
    }

    fn render_frame(&mut self, delta: f32) -> Result<(), String> {
        self.process_pending_commands();
        self.sync_overrides();
        // Keep the Cubism frame order explicit so face tracking is applied before
        // physics. ModelAnimator::update() performs physics and mesh generation
        // internally; calling it here and then applying FaceTrack would advance
        // physics twice and make it consume stale (pre-tracking) head parameters.
        let delta = delta.clamp(0.0, MAX_FRAME_DELTA);
        let animator = &mut self.avatar.animator;
        let runtime = &mut self.avatar.runtime;
        runtime.reset_parameters();
        runtime.reset_part_opacities();
        // Reapply persistent user visibility overrides after clearing the
        // frame-local opacity state. All other parts keep Cubism pose fading.
        for part_id in &self.avatar.hidden_parts {
            let _ = runtime.set_part_opacity(part_id, 0.0);
        }
        runtime.set_opacity(1.0);

        animator.motions.tick(delta);
        animator.motions.apply(runtime);
        if let Some(blink) = animator.eye_blink.as_mut() {
            blink.update(runtime, &animator.motions, delta);
        }
        if let Some(breath) = animator.breath.as_mut() {
            breath.update(runtime, delta);
        }
        if let Some(look_at) = animator.look_at.as_mut() {
            look_at.update(runtime, delta);
        }
        if let Some(lip_sync) = animator.lip_sync.as_mut() {
            lip_sync.set_level(f32::from_bits(LIP_SYNC_LEVEL_BITS.load(Ordering::Relaxed)));
            lip_sync.apply(runtime);
        }
        runtime.apply_parameter_overrides();

        // Read every channel from one committed FaceTrack frame. This prevents
        // a half-updated JNI frame from briefly combining mismatched face signals.
        let face_snapshot = read_face_tracking_snapshot();
        let targets = face_snapshot.targets;
        let smoothing = face_snapshot.smoothing.clamp(0.0, 0.95);
        let face_active = face_snapshot.active;
        // FaceLandmarker results arrive only when inference completes (often
        // 8-15 Hz on older phones), while this loop can render at 30-60 Hz.
        // Estimate velocity only when the committed JNI sequence changes; using
        // render delta here would divide one new inference sample by 1/30 or 1/60
        // and make One Euro think every low-FPS expression was an extreme spike.
        let sample_delta = if self.last_face_sample_sequence != Some(face_snapshot.sequence) {
            let has_previous_sample = self.last_face_sample_sequence.is_some();
            let elapsed = self.last_face_sample_at.elapsed().as_secs_f32();
            self.last_face_sample_sequence = Some(face_snapshot.sequence);
            self.last_face_sample_at = Instant::now();
            Some(if has_previous_sample && elapsed.is_finite() { elapsed } else { 0.0 })
        } else {
            None
        };
        update_face_filter(
            &mut self.smoothed_face,
            &mut self.previous_face_target,
            &mut self.face_derivative,
            targets,
            delta,
            sample_delta,
            smoothing,
            face_active,
        );

        let yaw = self.smoothed_face[0] * 0.5;
        let pitch = self.smoothed_face[1] * -0.5;
        let roll = self.smoothed_face[2] * -0.5;
        let lip_level = f32::from_bits(LIP_SYNC_LEVEL_BITS.load(Ordering::Relaxed))
            .clamp(0.0, 1.0);
        // The microphone owns mouth opening exclusively while active, including
        // silence. Otherwise the calibrated face-jaw channel is authoritative.
        let mouth_open = resolve_mouth_open(
            self.smoothed_face[7], lip_level, LIP_SYNC_ACTIVE.load(Ordering::Relaxed));
        let mut values = [
            yaw, pitch, roll,
            self.smoothed_face[3].clamp(-1.0, 1.0),
            self.smoothed_face[4].clamp(-1.0, 1.0),
            self.smoothed_face[5].clamp(0.0, 1.0),
            self.smoothed_face[6].clamp(0.0, 1.0),
            mouth_open,
            self.smoothed_face[8].clamp(-1.0, 1.0),
            self.smoothed_face[9].clamp(-1.0, 1.0),
            self.smoothed_face[10].clamp(-1.0, 1.0),
            self.smoothed_face[11].clamp(0.0, 1.0),
            self.smoothed_face[12].clamp(0.0, 1.0),
            self.smoothed_face[13].clamp(0.0, 1.0),
        ];
        // User tuning (per-direction gain, dead zone, inversion). The defaults
        // are the identity transform, so untuned behavior is unchanged.
        for (position, value) in values.iter_mut().enumerate() {
            *value = tune_channel(position, *value);
        }
        for (position, (index, value)) in self.avatar.face_parameter_indices.iter()
                .zip(values).enumerate() {
            // With no camera session, let the model's procedural blink run until
            // the smoothed eyelid target has actually transitioned toward closed.
            if !face_active && (position == 5 || position == 6)
                    && self.smoothed_face[position] > 0.5 {
                continue;
            }
            if let Some(parameter_index) = index {
                runtime.set_parameter_by_index(*parameter_index, value);
            }
        }
        // Layer explicitly selected Cubism expressions over current face tracking.
        // This lets exp3.json additive/multiply/overwrite blends affect the live pose
        // instead of being erased by FaceTrack on every rendered frame.
        animator.expressions.tick(delta);
        animator.expressions.apply(runtime);
        // Blend the live smile/brow/squint channels with a selected exp3 expression
        // instead of letting either source completely suppress the other.
        let expression_active = !animator.expressions.is_empty();
        for position in 8..14 {
            if let Some(parameter_index) = self.avatar.face_parameter_indices[position] {
                let tracked_value = values[position];
                if face_active && expression_active {
                    let current = runtime.parameter_value_by_index(parameter_index)
                        .unwrap_or(tracked_value);
                    runtime.set_parameter_by_index(
                        parameter_index, current + (tracked_value - current) * 0.5);
                } else if face_active {
                    runtime.set_parameter_by_index(parameter_index, tracked_value);
                }
            }
        }
        // Keep live head pose, gaze, eyelids and mouth opening authoritative after
        // expression blending. This prevents an exp3.json from freezing eye tracking
        // or cancelling microphone lip-sync while still allowing expressions to
        // animate brows, mouth shape, eye-smile and custom model parameters.
        for (position, (index, value)) in self.avatar.face_parameter_indices.iter()
                .zip(values).enumerate() {
            if position > 7 { break; }
            if !face_active && (position == 5 || position == 6)
                    && self.smoothed_face[position] > 0.5 {
                continue;
            }
            if let Some(parameter_index) = index {
                runtime.set_parameter_by_index(*parameter_index, value);
            }
        }
        // Outputs configured through vtuberdroid-map.txt (custom parameter ids,
        // gain and offset). They follow the same eyelid rule as the defaults.
        for target in &self.avatar.extra_targets {
            if !face_active && (target.channel == 5 || target.channel == 6)
                    && self.smoothed_face[target.channel] > 0.5 {
                continue;
            }
            runtime.set_parameter_by_index(
                target.parameter_index,
                values[target.channel] * target.gain + target.offset,
            );
        }
        // Independent wardrobe/accessory layers are applied after face tracking and
        // facial expressions. runtime.reset_parameters() at frame start prevents
        // additive exp3 values from accumulating between frames.
        for (_, variant) in &self.avatar.variants {
            variant.apply(runtime);
        }
        // Apply model-authored Cubism physics when the model includes physics3.json.
        let physics_step = 1.0 / PHYSICS_FPS.load(Ordering::Relaxed).clamp(10, 60) as f32;
        self.physics_accumulator = (self.physics_accumulator + delta)
            .min(physics_step * MAX_PHYSICS_STEPS_PER_RENDER_FRAME as f32);
        let physics_updates = take_physics_steps(&mut self.physics_accumulator, physics_step);
        for _ in 0..physics_updates {
            runtime.apply_physics(physics_step);
        }

        // Fallback body inertia for models without a physics3.json. This does
        // not invent hair rigging: it drives the standard body-angle parameters
        // when the model exposes them, adding a small damped lag behind head motion.
        let dt = delta.clamp(0.001, 0.05);
        let body_targets = if face_active {
            [
                (self.smoothed_face[0] * 0.12).clamp(-8.0, 8.0),
                (self.smoothed_face[1] * 0.10).clamp(-7.0, 7.0),
                (self.smoothed_face[2] * -0.10).clamp(-7.0, 7.0),
            ]
        } else {
            [0.0, 0.0, 0.0]
        };
        if !self.avatar.model_physics_loaded {
        for axis in 0..3 {
            let acceleration = (body_targets[axis] - self.avatar.body_spring[axis]) * 30.0
                - self.avatar.body_velocity[axis] * 9.0;
            self.avatar.body_velocity[axis] += acceleration * dt;
            self.avatar.body_spring[axis] =
                (self.avatar.body_spring[axis] + self.avatar.body_velocity[axis] * dt)
                    .clamp(-10.0, 10.0);
            if let Some(parameter_index) = self.avatar.body_parameter_indices[axis] {
                runtime.set_parameter_by_index(
                    parameter_index, self.avatar.body_spring[axis]);
            }
        }
        }

        runtime.apply_pose(delta);
        // Apply user overrides last so model physics, fallback inertia and pose
        // fading cannot overwrite a value the user explicitly fixed.
        // User overrides from the model controls screen win over everything above:
        // part opacity (hide/show any part) and fixed parameter values.
        for (index, value) in &self.avatar.part_overrides {
            runtime.set_part_opacity_by_index(*index, *value);
        }
        for (index, value) in &self.avatar.parameter_overrides {
            runtime.set_parameter_by_index(*index, *value);
        }
        runtime.update_meshes()
            .ok_or_else(|| "face tracking mesh update failed".to_string())?;

        let frame = match self.surface.get_current_texture() {
            wgpu::CurrentSurfaceTexture::Success(frame)
            | wgpu::CurrentSurfaceTexture::Suboptimal(frame) => frame,
            wgpu::CurrentSurfaceTexture::Lost | wgpu::CurrentSurfaceTexture::Outdated => {
                self.surface.configure(&self.device, &self.config);
                return Ok(());
            }
            wgpu::CurrentSurfaceTexture::Timeout | wgpu::CurrentSurfaceTexture::Occluded => {
                return Ok(());
            }
            wgpu::CurrentSurfaceTexture::Validation => {
                return Err("surface validation failed".into());
            }
        };

        let view = frame.texture.create_view(&wgpu::TextureViewDescriptor::default());
        let mut encoder = self.device.create_command_encoder(&wgpu::CommandEncoderDescriptor {
            label: Some("VtuberDroid transparent model frame"),
        });

        // Clear the whole overlay to alpha=0. The model renderer then writes
        // only its meshes and masks, leaving every other pixel transparent.
        {
            let _pass = encoder.begin_render_pass(&wgpu::RenderPassDescriptor {
                label: Some("transparent-overlay-clear"),
                color_attachments: &[Some(wgpu::RenderPassColorAttachment {
                    view: &view,
                    depth_slice: None,
                    resolve_target: None,
                    ops: wgpu::Operations {
                        load: wgpu::LoadOp::Clear(wgpu::Color::TRANSPARENT),
                        store: wgpu::StoreOp::Store,
                    },
                })],
                depth_stencil_attachment: None,
                timestamp_writes: None,
                occlusion_query_set: None,
                multiview_mask: None,
            });
        }

        self.avatar.renderer.render(
            &self.queue,
            &mut encoder,
            &self.avatar.runtime,
            &self.avatar.textures,
            &self.avatar.transform,
            &view,
            None,
        ).map_err(|e| format!("model render failed: {e}"))?;

        self.queue.submit([encoder.finish()]);
        self.queue.present(frame);
        Ok(())
    }
}

/// Hysteretic FPS controller: preserve the requested high rate when it is
/// sustainable, fall back to 30 FPS after sustained overload, and only retry
/// the higher target after several seconds of measured headroom.
#[derive(Default)]
struct AdaptiveRenderCap {
    current_fps: u32,
    overloaded_frames: u32,
    headroom_frames: u32,
}

impl AdaptiveRenderCap {
    fn update(&mut self, requested_fps: u32, cpu_render_work: Duration) -> u32 {
        let requested = requested_fps.clamp(10, 60);
        let requested_frame_budget_ns = 1_000_000_000u64 / u64::from(requested);
        let overload_threshold = Duration::from_nanos(requested_frame_budget_ns + 500_000);
        let recovery_threshold = Duration::from_nanos(requested_frame_budget_ns * 3 / 4);
        if requested <= 30 {
            self.current_fps = requested;
            self.overloaded_frames = 0;
            self.headroom_frames = 0;
            return self.current_fps;
        }

        if self.current_fps == 0 || self.current_fps > requested {
            self.current_fps = requested;
            self.overloaded_frames = 0;
            self.headroom_frames = 0;
            // Do not return here: the first rendered frame must also count
            // toward overload detection when the device is already too slow.
        }

        if self.current_fps < requested {
            // Recovery needs comfortable headroom, not merely one good frame.
            if cpu_render_work < recovery_threshold {
                self.headroom_frames = self.headroom_frames.saturating_add(1);
            } else {
                self.headroom_frames = 0;
            }
            if self.headroom_frames >= 180 {
                self.current_fps = requested;
                self.headroom_frames = 0;
                self.overloaded_frames = 0;
            }
        } else {
            // A small tolerance above the requested frame budget filters jitter.
            if cpu_render_work > overload_threshold {
                self.overloaded_frames = self.overloaded_frames.saturating_add(1);
            } else {
                self.overloaded_frames = 0;
            }
            if self.overloaded_frames >= 30 {
                self.current_fps = 30;
                self.overloaded_frames = 0;
                self.headroom_frames = 0;
            }
        }
        self.current_fps
    }
}

fn resolve_parameter_index(parameter_ids: &[String], aliases: &[&str]) -> Option<usize> {
    // Prefer exact standard IDs before case-insensitive aliases.
    for alias in aliases {
        if let Some(index) = parameter_ids.iter().position(|id| id.as_str() == *alias) {
            return Some(index);
        }
    }
    for alias in aliases {
        if let Some(index) = parameter_ids.iter().position(|id| id.eq_ignore_ascii_case(*alias)) {
            return Some(index);
        }
    }
    None
}

/// Pure per-channel tuning used by the render loop (and unit tests).
/// `deadzone` is a fraction of the channel's full scale (30 for head angles,
/// 1 for everything else). Positive and negative values get separate gains.
fn apply_tuning(
    position: usize,
    value: f32,
    positive_gain: f32,
    negative_gain: f32,
    deadzone: f32,
    invert: bool,
) -> f32 {
    if !value.is_finite() {
        return value;
    }
    let full_scale = if position <= 2 { 30.0 } else { 1.0 };
    let mut tuned = if invert { -value } else { value };
    let threshold = deadzone.clamp(0.0, 0.5) * full_scale;
    let magnitude = tuned.abs();
    tuned = if magnitude <= threshold {
        0.0
    } else {
        tuned.signum() * (magnitude - threshold)
    };
    tuned * if tuned >= 0.0 { positive_gain } else { negative_gain }
}

fn tune_channel(position: usize, value: f32) -> f32 {
    let Some(settings) = CHANNEL_TUNING.get(position) else {
        return value;
    };
    apply_tuning(
        position,
        value,
        f32::from_bits(settings[0].load(Ordering::Relaxed)),
        f32::from_bits(settings[1].load(Ordering::Relaxed)),
        f32::from_bits(settings[2].load(Ordering::Relaxed)),
        f32::from_bits(settings[3].load(Ordering::Relaxed)) > 0.5,
    )
}

#[derive(Debug, Clone, PartialEq)]
struct MapEntry {
    channel: usize,
    parameter: String,
    gain: f32,
    offset: f32,
}

/// Parses `vtuberdroid-map.txt`. Lines look like
/// `mouth_open = MyMouthParam, gain=1.2, offset=0`; `#` starts a comment.
fn parse_face_map(text: &str) -> Vec<MapEntry> {
    let mut entries = Vec::new();
    for raw in text.lines() {
        let line = raw.split('#').next().unwrap_or("").trim();
        if line.is_empty() {
            continue;
        }
        let Some((name, rest)) = line.split_once('=') else { continue; };
        let name = name.trim().to_ascii_lowercase();
        let Some(channel) = FACE_CHANNEL_NAMES.iter().position(|candidate| *candidate == name) else {
            continue;
        };
        let mut tokens = rest.split(',');
        let parameter = tokens.next().unwrap_or("").trim();
        if parameter.is_empty() {
            continue;
        }
        let mut gain = 1.0_f32;
        let mut offset = 0.0_f32;
        for token in tokens {
            let Some((key, value)) = token.split_once('=') else { continue; };
            let Ok(number) = value.trim().parse::<f32>() else { continue; };
            if !number.is_finite() {
                continue;
            }
            match key.trim().to_ascii_lowercase().as_str() {
                "gain" | "scale" => gain = number.clamp(-10.0, 10.0),
                "offset" => offset = number.clamp(-100.0, 100.0),
                _ => {}
            }
        }
        entries.push(MapEntry { channel, parameter: parameter.to_string(), gain, offset });
    }
    entries
}

fn valid_override_id(id: &str) -> bool {
    !id.is_empty() && !id.chars().any(|c| matches!(c, '\t' | '\n' | '\r'))
}

fn serialize_overrides(
    parts: &BTreeMap<String, f32>,
    parameters: &BTreeMap<String, f32>,
) -> String {
    let mut output = String::new();
    for (id, value) in parts {
        if valid_override_id(id) {
            output.push_str(&format!("P\t{id}\t{value}\n"));
        }
    }
    for (id, value) in parameters {
        if valid_override_id(id) {
            output.push_str(&format!("R\t{id}\t{value}\n"));
        }
    }
    output
}

fn parse_overrides(text: &str) -> (BTreeMap<String, f32>, BTreeMap<String, f32>) {
    let mut parts = BTreeMap::new();
    let mut parameters = BTreeMap::new();
    for line in text.lines() {
        let mut fields = line.splitn(3, '\t');
        let (Some(kind), Some(id), Some(value)) = (fields.next(), fields.next(), fields.next()) else {
            continue;
        };
        let Ok(value) = value.trim().parse::<f32>() else { continue; };
        if !value.is_finite() || !valid_override_id(id) {
            continue;
        }
        match kind {
            "P" => { parts.insert(id.to_string(), value.clamp(0.0, 1.0)); }
            "R" => { parameters.insert(id.to_string(), value); }
            _ => {}
        }
    }
    (parts, parameters)
}

fn json_escape(value: &str) -> String {
    let mut output = String::with_capacity(value.len() + 2);
    for ch in value.chars() {
        match ch {
            '"' => output.push_str("\\\""),
            '\\' => output.push_str("\\\\"),
            '\n' => output.push_str("\\n"),
            '\r' => output.push_str("\\r"),
            '\t' => output.push_str("\\t"),
            c if (c as u32) < 0x20 => output.push_str(&format!("\\u{:04x}", c as u32)),
            c => output.push(c),
        }
    }
    output
}

fn json_number(value: f32) -> String {
    if value.is_finite() {
        format!("{value}")
    } else {
        "0".to_string()
    }
}

fn compute_model_key(model_path: &Path) -> String {
    let mut hasher = DefaultHasher::new();
    model_path.hash(&mut hasher);
    format!("{:016x}", hasher.finish())
}

fn state_directory() -> Option<PathBuf> {
    lock(&STATE_DIR).clone()
}

fn overrides_file(key: &str) -> Option<PathBuf> {
    state_directory().map(|directory| directory.join(format!("overrides-{key}.txt")))
}

fn write_atomically(path: &Path, contents: &str) -> io::Result<()> {
    if let Some(parent) = path.parent() {
        fs::create_dir_all(parent)?;
    }
    let temporary = path.with_extension("tmp");
    fs::write(&temporary, contents)?;
    fs::rename(&temporary, path)
}

fn load_saved_overrides(key: &str) {
    let (parts, parameters) = overrides_file(key)
        .and_then(|path| fs::read_to_string(path).ok())
        .map(|text| parse_overrides(&text))
        .unwrap_or_default();
    *lock(&PART_OVERRIDES) = parts;
    *lock(&PARAMETER_OVERRIDES) = parameters;
    OVERRIDE_GENERATION.fetch_add(1, Ordering::AcqRel);
    OVERRIDES_DIRTY.store(false, Ordering::Relaxed);
}

fn save_overrides(key: &str) {
    let Some(path) = overrides_file(key) else { return; };
    let text = serialize_overrides(&lock(&PART_OVERRIDES), &lock(&PARAMETER_OVERRIDES));
    if let Err(error) = write_atomically(&path, &text) {
        warn!("[engine] could not save model overrides: {error}");
    }
}

/// Writes `model-info.json` (parts and parameters of the loaded model) to the
/// state directory so the Android controls screen can list them.
fn write_model_info(runtime: &mocari::ModelRuntime, model_path: &Path, key: &str) {
    let Some(directory) = state_directory() else { return; };
    let mut output = String::with_capacity(4096);
    output.push_str("{\"model\":\"");
    output.push_str(&json_escape(&model_path.display().to_string()));
    output.push_str("\",\"model_key\":\"");
    output.push_str(key);
    output.push_str("\",\"parts\":[");
    for (position, id) in runtime.part_ids().iter().enumerate() {
        if position > 0 {
            output.push(',');
        }
        output.push('"');
        output.push_str(&json_escape(id));
        output.push('"');
    }
    output.push_str("],\"parameters\":[");
    for (position, info) in runtime.parameter_infos().enumerate() {
        if position > 0 {
            output.push(',');
        }
        output.push_str(&format!(
            "{{\"id\":\"{}\",\"min\":{},\"max\":{},\"default\":{}}}",
            json_escape(info.id()),
            json_number(info.minimum()),
            json_number(info.maximum()),
            json_number(info.default()),
        ));
    }
    output.push_str("]}");
    if let Err(error) = write_atomically(&directory.join("model-info.json"), &output) {
        warn!("[engine] could not write model info: {error}");
    }
}

fn read_c_string(pointer: *const c_char) -> Option<String> {
    if pointer.is_null() {
        return None;
    }
    let value = unsafe { CStr::from_ptr(pointer) }.to_string_lossy().into_owned();
    if value.trim().is_empty() { None } else { Some(value) }
}


#[cfg(test)]
mod parameter_mapping_tests {
    use std::time::Duration;
    use super::{
        MAX_PHYSICS_STEPS_PER_RENDER_FRAME,
        model_fit_scale,
        one_euro_alpha,
        resolve_mouth_open,
        resolve_parameter_index,
        take_physics_steps,
        AdaptiveRenderCap,
        read_face_tracking_snapshot,
        update_face_filter,
        vtuber_engine_set_face_tracking,
    };

    #[test]
    fn adaptive_render_cap_drops_to_thirty_after_sustained_overload() {
        let mut cap = AdaptiveRenderCap::default();
        assert_eq!(cap.update(60, Duration::from_millis(10)), 60);
        for _ in 0..29 {
            assert_eq!(cap.update(60, Duration::from_millis(22)), 60);
        }
        assert_eq!(cap.update(60, Duration::from_millis(22)), 30);
    }

    #[test]
    fn adaptive_render_cap_detects_a_frame_time_that_misses_sixty_fps() {
        let mut cap = AdaptiveRenderCap::default();
        for _ in 0..29 {
            cap.update(60, Duration::from_micros(17_500));
            assert_eq!(cap.current_fps, 60);
        }
        assert_eq!(cap.update(60, Duration::from_micros(17_500)), 30);
    }

    #[test]
    fn adaptive_render_cap_respects_intermediate_requested_rates() {
        let mut cap = AdaptiveRenderCap::default();
        for _ in 0..50 {
            assert_eq!(cap.update(40, Duration::from_millis(22)), 40);
        }
        for _ in 0..29 {
            assert_eq!(cap.update(40, Duration::from_millis(27)), 40);
        }
        assert_eq!(cap.update(40, Duration::from_millis(27)), 30);
    }

    #[test]
    fn adaptive_render_cap_requires_sustained_headroom_before_recovery() {
        let mut cap = AdaptiveRenderCap::default();
        for _ in 0..30 { cap.update(60, Duration::from_millis(22)); }
        assert_eq!(cap.current_fps, 30);
        for _ in 0..179 {
            assert_eq!(cap.update(60, Duration::from_millis(10)), 30);
        }
        assert_eq!(cap.update(60, Duration::from_millis(10)), 60);
    }

    #[test]
    fn adaptive_render_cap_respects_manual_thirty_fps_setting() {
        let mut cap = AdaptiveRenderCap::default();
        for _ in 0..500 {
            assert_eq!(cap.update(30, Duration::from_millis(3)), 30);
        }
    }

    #[test]
    fn adaptive_render_cap_resets_overload_counter_after_a_fast_frame() {
        let mut cap = AdaptiveRenderCap::default();
        for _ in 0..29 { cap.update(60, Duration::from_millis(22)); }
        assert_eq!(cap.update(60, Duration::from_millis(10)), 60);
        for _ in 0..29 { cap.update(60, Duration::from_millis(22)); }
        assert_eq!(cap.update(60, Duration::from_millis(10)), 60);
    }

    #[test]
    fn face_tracking_snapshot_contains_all_channels_from_one_update() {
        vtuber_engine_set_face_tracking(
            true, 12.0, -8.0, 3.0,
            0.82, 0.91, 0.25, -0.35, 0.4,
            -0.2, 0.1, -0.1, 0.2, 0.3, 0.4, 0.55,
        );
        let snapshot = read_face_tracking_snapshot();
        assert!(snapshot.active);
        assert_eq!(snapshot.targets[0], 12.0);
        assert_eq!(snapshot.targets[1], -8.0);
        assert_eq!(snapshot.targets[5], 0.82);
        assert_eq!(snapshot.targets[6], 0.91);
        assert_eq!(snapshot.targets[7], 0.4);
        assert_eq!(snapshot.smoothing, 0.55);
    }

    #[test]
    fn face_filter_velocity_uses_inference_sample_delta_not_render_delta() {
        let mut smoothed_a = [0.0f32; 14];
        let mut previous_a = [0.0f32; 14];
        let mut derivative_a = [0.0f32; 14];
        let mut smoothed_b = [0.0f32; 14];
        let mut previous_b = [0.0f32; 14];
        let mut derivative_b = [0.0f32; 14];
        let mut targets = [0.0f32; 14];
        targets[8] = 1.0;

        update_face_filter(
            &mut smoothed_a, &mut previous_a, &mut derivative_a,
            targets, 1.0 / 30.0, Some(0.125), 0.4, true,
        );
        update_face_filter(
            &mut smoothed_b, &mut previous_b, &mut derivative_b,
            targets, 1.0 / 60.0, Some(0.125), 0.4, true,
        );

        assert!(derivative_a[8] > 0.0);
        assert!((derivative_a[8] - derivative_b[8]).abs() < 0.0001);
    }

    #[test]
    fn held_inference_sample_does_not_rewrite_velocity_history_each_render() {
        let mut smoothed = [0.0f32; 14];
        let mut previous = [0.0f32; 14];
        let mut derivative = [0.0f32; 14];
        let mut targets = [0.0f32; 14];
        targets[8] = 1.0;

        update_face_filter(
            &mut smoothed, &mut previous, &mut derivative,
            targets, 1.0 / 30.0, Some(0.125), 0.4, true,
        );
        let measured_velocity = derivative[8];
        for _ in 0..5 {
            update_face_filter(
                &mut smoothed, &mut previous, &mut derivative,
                targets, 1.0 / 30.0, None, 0.4, true,
            );
        }

        assert!((derivative[8] - measured_velocity).abs() < 0.0001);
        assert_eq!(previous[8], 1.0);
    }

    #[test]
    fn expression_channels_are_smoothed_more_than_head_pose() {
        let mut smoothed = [0.0f32; 14];
        let mut previous = [0.0f32; 14];
        let mut derivative = [0.0f32; 14];
        let mut targets = [0.0f32; 14];
        targets[0] = 60.0;
        targets[8] = 1.0;

        update_face_filter(
            &mut smoothed, &mut previous, &mut derivative,
            targets, 1.0 / 30.0, Some(0.125), 0.4, true,
        );

        assert!(smoothed[8] > 0.0);
        assert!(smoothed[8] < smoothed[0]);
        assert!(smoothed[8] < 1.0);
    }

    #[test]
    fn active_microphone_exclusively_owns_mouth_even_during_silence() {
        assert_eq!(resolve_mouth_open(0.9, 0.0, true), 0.0);
        assert_eq!(resolve_mouth_open(0.2, 0.7, true), 0.7);
    }

    #[test]
    fn disabling_microphone_restores_face_mouth_control() {
        assert_eq!(resolve_mouth_open(0.65, 0.9, false), 0.65);
    }

    #[test]
    fn one_euro_alpha_increases_with_motion_cutoff() {
        let slow = one_euro_alpha(1.0 / 30.0, 1.2);
        let fast = one_euro_alpha(1.0 / 30.0, 5.0);
        assert!(fast > slow);
        assert!(slow > 0.0 && fast < 1.0);
    }

    #[test]
    fn one_euro_alpha_is_frame_time_aware() {
        let thirty_fps = one_euro_alpha(1.0 / 30.0, 2.0);
        let sixty_fps = one_euro_alpha(1.0 / 60.0, 2.0);
        assert!(thirty_fps > sixty_fps);
    }

    #[test]
    fn standard_parameter_id_has_priority() {
        let ids = vec!["AngleX".to_string(), "ParamAngleX".to_string()];
        assert_eq!(resolve_parameter_index(&ids, &["ParamAngleX", "AngleX"]), Some(1));
    }

    #[test]
    fn common_artist_alias_is_resolved_case_insensitively() {
        let ids = vec!["headroll".to_string()];
        assert_eq!(resolve_parameter_index(&ids, &["ParamAngleZ", "HeadRoll"]), Some(0));
    }

    #[test]
    fn common_cubism_head_aliases_are_resolved() {
        let ids = vec!["ParamHeadAngleX".to_string(), "ParamHeadY".to_string()];
        assert_eq!(resolve_parameter_index(&ids, &["ParamAngleX", "ParamHeadAngleX"]), Some(0));
        assert_eq!(resolve_parameter_index(&ids, &["ParamAngleY", "ParamHeadY"]), Some(1));
    }

    #[test]
    fn missing_parameter_is_not_guessed() {
        let ids = vec!["ParamAngleX".to_string()];
        assert_eq!(resolve_parameter_index(&ids, &["ParamAngleZ", "HeadRoll"]), None);
    }

    #[test]
    fn portrait_viewport_fits_a_wide_model_without_horizontal_cropping() {
        let aspect = 1080.0 / 2460.0;
        let (scale_x, scale_y) = model_fit_scale(5.0, 2.0, aspect).unwrap();
        assert!(5.0 * scale_x <= 1.85 + 0.0001);
        assert!(2.0 * scale_y <= 1.85 + 0.0001);
        assert!((5.0 * scale_x - 1.85).abs() < 0.0001);
    }

    #[test]
    fn landscape_viewport_fits_a_tall_model_without_vertical_cropping() {
        let aspect = 2460.0 / 1080.0;
        let (scale_x, scale_y) = model_fit_scale(2.0, 5.0, aspect).unwrap();
        assert!(2.0 * scale_x <= 1.85 + 0.0001);
        assert!(5.0 * scale_y <= 1.85 + 0.0001);
        assert!((5.0 * scale_y - 1.85).abs() < 0.0001);
    }

    #[test]
    fn invalid_model_bounds_do_not_create_a_transform() {
        assert!(model_fit_scale(0.0, 2.0, 0.5).is_none());
        assert!(model_fit_scale(2.0, f32::NAN, 0.5).is_none());
        assert!(model_fit_scale(2.0, 2.0, 0.0).is_none());
    }

    #[test]
    fn physics_at_sixty_fps_keeps_up_with_ten_fps_rendering() {
        let step = 1.0 / 60.0;
        let mut accumulator = 0.1;
        let updates = take_physics_steps(&mut accumulator, step);
        assert_eq!(updates, MAX_PHYSICS_STEPS_PER_RENDER_FRAME);
        assert!(accumulator < 0.0001);
    }

    #[test]
    fn lower_physics_rate_accumulates_between_render_frames() {
        let step = 1.0 / 30.0;
        let mut accumulator = 1.0 / 60.0;
        assert_eq!(take_physics_steps(&mut accumulator, step), 0);
        accumulator += 1.0 / 60.0;
        assert_eq!(take_physics_steps(&mut accumulator, step), 1);
        assert!(accumulator < 0.0001);
    }
}

#[cfg(test)]
mod compatibility_tests {
    use std::collections::BTreeMap;

    use super::{
        MapEntry,
        apply_tuning,
        json_escape,
        parse_face_map,
        parse_overrides,
        serialize_overrides,
        valid_override_id,
    };

    #[test]
    fn default_tuning_is_identity() {
        assert_eq!(apply_tuning(0, 12.0, 1.0, 1.0, 0.0, false), 12.0);
        assert_eq!(apply_tuning(0, -5.0, 1.0, 1.0, 0.0, false), -5.0);
        assert_eq!(apply_tuning(5, 1.0, 1.0, 1.0, 0.0, false), 1.0);
    }

    #[test]
    fn positive_and_negative_directions_have_separate_gains() {
        assert_eq!(apply_tuning(1, 10.0, 2.0, 0.5, 0.0, false), 20.0);
        assert_eq!(apply_tuning(1, -10.0, 2.0, 0.5, 0.0, false), -5.0);
    }

    #[test]
    fn dead_zone_ignores_small_values_and_shifts_large_ones() {
        assert_eq!(apply_tuning(3, 0.05, 1.0, 1.0, 0.1, false), 0.0);
        assert!((apply_tuning(3, 0.3, 1.0, 1.0, 0.1, false) - 0.2).abs() < 1e-6);
        // Head angles use a 30 degree full scale: 10% is 3 degrees.
        assert_eq!(apply_tuning(0, 2.0, 1.0, 1.0, 0.1, false), 0.0);
    }

    #[test]
    fn inversion_flips_the_sign_before_gain() {
        assert!((apply_tuning(4, 0.4, 1.0, 1.0, 0.0, true) + 0.4).abs() < 1e-6);
        assert_eq!(apply_tuning(4, 0.4, 2.0, 0.5, 0.0, true), -0.2);
    }

    #[test]
    fn non_finite_values_pass_through_untouched() {
        assert!(apply_tuning(0, f32::NAN, 2.0, 2.0, 0.1, true).is_nan());
    }

    #[test]
    fn face_map_parses_ids_gain_and_offset_and_skips_bad_lines() {
        let entries = parse_face_map(
            "# comment\nhead_yaw = MyAngle, gain=-1.5, offset=2\nMOUTH_OPEN=ParamA\nbogus=X\nnoequals\nhead_pitch =\n",
        );
        assert_eq!(entries.len(), 2);
        assert_eq!(
            entries[0],
            MapEntry { channel: 0, parameter: "MyAngle".to_string(), gain: -1.5, offset: 2.0 },
        );
        assert_eq!(entries[1].channel, 7);
        assert_eq!(entries[1].parameter, "ParamA");
        assert_eq!(entries[1].gain, 1.0);
        assert_eq!(entries[1].offset, 0.0);
    }

    #[test]
    fn overrides_round_trip_through_the_state_file_format() {
        let mut parts = BTreeMap::new();
        parts.insert("Hat".to_string(), 0.0_f32);
        parts.insert("Cape".to_string(), 1.0_f32);
        let mut parameters = BTreeMap::new();
        parameters.insert("ParamX".to_string(), 0.25_f32);
        let text = serialize_overrides(&parts, &parameters);
        let (parsed_parts, parsed_parameters) = parse_overrides(&text);
        assert_eq!(parsed_parts, parts);
        assert_eq!(parsed_parameters, parameters);
    }

    #[test]
    fn invalid_override_lines_are_ignored_and_part_values_are_clamped() {
        let (parts, parameters) = parse_overrides("P\t\t1\nX\tA\t1\nP\tA\tnan\nP\tB\t5\nbad line\n");
        assert_eq!(parts.len(), 1);
        assert_eq!(parts.get("B"), Some(&1.0));
        assert!(parameters.is_empty());
    }

    #[test]
    fn override_ids_reject_separators() {
        assert!(valid_override_id("ParamHat"));
        assert!(!valid_override_id(""));
        assert!(!valid_override_id("a\tb"));
        assert!(!valid_override_id("a\nb"));
    }

    #[test]
    fn json_strings_are_escaped() {
        assert_eq!(json_escape("a\"b\\c\n"), "a\\\"b\\\\c\\n");
        assert_eq!(json_escape("\u{1}"), "\\u0001");
        assert_eq!(json_escape("plain"), "plain");
    }
}

fn resolve_mouth_open(face_level: f32, microphone_level: f32, microphone_active: bool) -> f32 {
    if microphone_active {
        microphone_level.clamp(0.0, 1.0)
    } else {
        face_level.clamp(0.0, 1.0)
    }
}


// One Euro filter state is split across inference samples and render frames.
// Derivatives use the real elapsed time between *new inference results*;
// interpolation uses the render-frame delta. This prevents low inference FPS
// from being misread as very fast facial motion.
fn face_channel_bounds(position: usize) -> (f32, f32) {
    match position {
        0..=2 => (-60.0, 60.0),
        3..=4 | 8..=10 => (-1.0, 1.0),
        _ => (0.0, 1.0),
    }
}

fn update_face_filter(
    smoothed: &mut [f32; FACE_CHANNEL_COUNT],
    previous_sample: &mut [f32; FACE_CHANNEL_COUNT],
    derivative: &mut [f32; FACE_CHANNEL_COUNT],
    targets: [f32; FACE_CHANNEL_COUNT],
    render_delta: f32,
    sample_delta: Option<f32>,
    smoothing: f32,
    active: bool,
) {
    let render_dt = render_delta.clamp(0.001, 0.10);
    let base_cutoff = if active {
        1.2 + (1.0 - smoothing.clamp(0.0, 0.95)) * 2.0
    } else {
        0.35
    };

    // A missing first timestamp or a long inference pause is not a velocity
    // measurement. Re-seed the input history without creating a huge derivative.
    if let Some(sample_dt) = sample_delta {
        let valid_sample_dt = sample_dt.is_finite() && sample_dt >= 0.008 && sample_dt <= 0.35;
        for position in 0..FACE_CHANNEL_COUNT {
            let target = targets[position];
            if !target.is_finite() { continue; }
            let (minimum, maximum) = face_channel_bounds(position);
            let bounded = target.clamp(minimum, maximum);
            let scale = if position <= 2 { 60.0 } else { 1.0 };
            if valid_sample_dt && active {
                let input_velocity = (bounded - previous_sample[position]) / scale / sample_dt;
                let derivative_alpha = one_euro_alpha(sample_dt, 1.0);
                derivative[position] += (input_velocity - derivative[position]) * derivative_alpha;
            } else {
                derivative[position] = 0.0;
            }
            previous_sample[position] = bounded;
        }
    }

    for position in 0..FACE_CHANNEL_COUNT {
        let target = targets[position];
        if !target.is_finite() { continue; }
        let (minimum, maximum) = face_channel_bounds(position);
        let bounded_target = target.clamp(minimum, maximum);

        // Head pose stays responsive. Eyelids and mouth preserve deliberate
        // fast movements, while brows, smile and cheek transitions use a lower
        // velocity response to avoid snapping when only a few inference frames
        // are available.
        let (cutoff_scale, beta) = match position {
            0..=2 => (1.00, 0.45),
            3..=4 => (1.10, 0.28),
            5..=6 => (1.20, 0.18),
            7 => (1.15, 0.22),
            _ => (0.62, 0.08),
        };
        let speed_response = if active { beta } else { 0.0 };
        let cutoff = (base_cutoff * cutoff_scale + speed_response * derivative[position].abs())
            .clamp(0.15, 20.0);
        let alpha = one_euro_alpha(render_dt, cutoff);
        smoothed[position] += (bounded_target - smoothed[position]) * alpha;
    }
}

fn one_euro_alpha(delta_seconds: f32, cutoff_hz: f32) -> f32 {
    let dt = delta_seconds.clamp(0.001, 0.35);
    let cutoff = cutoff_hz.clamp(0.01, 20.0);
    let tau = 1.0 / (std::f32::consts::TAU * cutoff);
    dt / (dt + tau)
}

fn model_fit_scale(model_width: f32, model_height: f32, aspect: f32) -> Option<(f32, f32)> {
    if !model_width.is_finite() || !model_height.is_finite() || !aspect.is_finite()
        || model_width <= 0.0 || model_height <= 0.0 || aspect <= 0.0 {
        return None;
    }

    // Matrix x/y scale must preserve the model's pixel aspect ratio:
    // scale_x = scale_y / (screen_width / screen_height).
    // In portrait, the maximum allowed vertical scale for width fitting is
    // 1.85 * aspect / model_width (not 1.85 / (model_width * aspect)).
    let fit_y = 1.85 / model_height;
    let fit_x = 1.85 * aspect / model_width;
    let scale_y = fit_x.min(fit_y);
    let scale_x = scale_y / aspect;
    Some((scale_x, scale_y))
}

fn take_physics_steps(accumulator: &mut f32, step: f32) -> u32 {
    if !step.is_finite() || step <= 0.0 || !accumulator.is_finite() {
        *accumulator = 0.0;
        return 0;
    }

    let mut updates = 0;
    while *accumulator + 0.000_001 >= step
        && updates < MAX_PHYSICS_STEPS_PER_RENDER_FRAME {
        *accumulator = (*accumulator - step).max(0.0);
        updates += 1;
    }
    updates
}

fn fit_model_matrix(
    meshes: &[mocari::moc3::Moc3DrawableMesh],
    width: u32,
    height: u32,
) -> Option<Matrix44> {
    let (mut min_x, mut min_y, mut max_x, mut max_y) =
        (f32::MAX, f32::MAX, f32::MIN, f32::MIN);
    for vertex in meshes.iter().flat_map(|mesh| mesh.vertices()) {
        let position = vertex.position();
        min_x = min_x.min(position[0]);
        min_y = min_y.min(position[1]);
        max_x = max_x.max(position[0]);
        max_y = max_y.max(position[1]);
    }
    let model_width = max_x - min_x;
    let model_height = max_y - min_y;
    if !model_width.is_finite() || !model_height.is_finite()
        || model_width <= 0.0 || model_height <= 0.0 {
        return None;
    }
    let aspect = width.max(1) as f32 / height.max(1) as f32;
    let (scale_x, scale_y) = model_fit_scale(model_width, model_height, aspect)?;
    let center_x = (min_x + max_x) * 0.5;
    let center_y = (min_y + max_y) * 0.5;
    let mut matrix = Matrix44::identity();
    matrix.scale(scale_x, scale_y);
    matrix.translate(-center_x * scale_x, -center_y * scale_y);
    Some(matrix)
}

#[no_mangle]
pub extern "C" fn vtuber_engine_run(
    window_ptr: *mut c_void,
    model_path: *const c_char,
    width: u32,
    height: u32,
) {
    let session = ENGINE_SESSION.fetch_add(1, Ordering::AcqRel).wrapping_add(1);
    SURFACE_WIDTH.store(width.max(1), Ordering::Relaxed);
    SURFACE_HEIGHT.store(height.max(1), Ordering::Relaxed);
    let _ = android_logger::init_once(
        android_logger::Config::default()
            .with_max_level(log::LevelFilter::Debug)
            .with_tag("VtuberDroid"),
    );
    PANIC_HOOK.call_once(|| {
        std::panic::set_hook(Box::new(|panic_info| {
            error!("[engine] Rust panic: {panic_info}");
        }));
    });

    if window_ptr.is_null() || model_path.is_null() {
        error!("[engine] invalid native window or model path");
        let _ = ENGINE_SESSION.compare_exchange(
            session, session.wrapping_add(1), Ordering::AcqRel, Ordering::Acquire
        );
        return;
    }

    let path = unsafe {
        CStr::from_ptr(model_path).to_string_lossy().into_owned()
    };
    info!("[engine] starting OpenGL ES model session={session}: {path} ({width}x{height})");

    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let mut engine = pollster::block_on(Engine::new(
            window_ptr,
            width.max(1),
            height.max(1),
            Path::new(&path),
        ))?;

        let mut render_cap = AdaptiveRenderCap::default();
        while ENGINE_SESSION.load(Ordering::Acquire) == session {
            let frame_start = Instant::now();
            let requested_fps = RENDER_FPS.load(Ordering::Relaxed).clamp(10, 60);
            let next_width = SURFACE_WIDTH.load(Ordering::Relaxed).max(1);
            let next_height = SURFACE_HEIGHT.load(Ordering::Relaxed).max(1);
            engine.resize(next_width, next_height);

            let now = Instant::now();
            let delta = now.duration_since(engine.last_frame).as_secs_f32()
                .clamp(0.0, MAX_FRAME_DELTA);
            engine.last_frame = now;

            if let Err(error) = engine.render_frame(delta) {
                error!("[engine] frame failed: {error}");
                if error.contains("model render failed") || error.contains("model update failed") {
                    break;
                }
            }

            // This measures CPU-side work through queue submission/present,
            // not GPU completion. GPU-bound models still need physical profiling.
            let cpu_render_work = frame_start.elapsed();
            let previous_fps = render_cap.current_fps;
            let effective_fps = render_cap.update(requested_fps, cpu_render_work);
            if effective_fps != previous_fps {
                if effective_fps < requested_fps {
                    warn!("[performance] CPU render work is above budget; automatically capped at {} FPS (requested {})",
                        effective_fps, requested_fps);
                } else {
                    info!("[performance] render target is now {} FPS", effective_fps);
                }
            }
            let frame_interval = Duration::from_nanos(1_000_000_000 / u64::from(effective_fps));
            if cpu_render_work < frame_interval {
                thread::sleep(frame_interval - cpu_render_work);
            }
        }
        if OVERRIDES_DIRTY.swap(false, Ordering::Relaxed) {
            save_overrides(&engine.avatar.model_key);
        }
        Ok::<(), String>(())
    }));

    match result {
        Ok(Ok(())) => info!("[engine] stopped"),
        Ok(Err(message)) => error!("[engine] startup failed: {message}"),
        Err(_) => error!("[engine] recovered from a rendering panic"),
    }
    let _ = ENGINE_SESSION.compare_exchange(
        session, session.wrapping_add(1), Ordering::AcqRel, Ordering::Acquire
    );
}

#[no_mangle]
pub extern "C" fn vtuber_engine_stop() {
    ENGINE_SESSION.fetch_add(1, Ordering::AcqRel);
}

#[no_mangle]
pub extern "C" fn vtuber_engine_resize(width: u32, height: u32) {
    SURFACE_WIDTH.store(width.max(1), Ordering::Relaxed);
    SURFACE_HEIGHT.store(height.max(1), Ordering::Relaxed);
}

#[no_mangle]
pub extern "C" fn vtuber_engine_set_lip_sync(level: f32) {
    if level.is_finite() {
        LIP_SYNC_LEVEL_BITS.store(level.clamp(0.0, 1.0).to_bits(), Ordering::Relaxed);
    }
}

#[no_mangle]
pub extern "C" fn vtuber_engine_set_lip_sync_active(active: bool) {
    LIP_SYNC_ACTIVE.store(active, Ordering::Relaxed);
}

#[no_mangle]
pub extern "C" fn vtuber_engine_set_face_tracking(
    enabled: bool, yaw: f32, pitch: f32, roll: f32,
    left_eye_open: f32, right_eye_open: f32,
    gaze_x: f32, gaze_y: f32, mouth_open: f32,
    mouth_form: f32, brow_left: f32, brow_right: f32,
    eye_squint_left: f32, eye_squint_right: f32,
    cheek_puff: f32, smoothing: f32,
) {
    // Odd means a FaceTrack write is in progress; Java serializes writers.
    FACE_TRACK_SEQUENCE.fetch_add(1, Ordering::AcqRel);
    if yaw.is_finite() { FACE_YAW_BITS.store(yaw.clamp(-60.0, 60.0).to_bits(), Ordering::Relaxed); }
    if pitch.is_finite() { FACE_PITCH_BITS.store(pitch.clamp(-60.0, 60.0).to_bits(), Ordering::Relaxed); }
    if roll.is_finite() { FACE_ROLL_BITS.store(roll.clamp(-60.0, 60.0).to_bits(), Ordering::Relaxed); }
    if left_eye_open.is_finite() { FACE_LEFT_EYE_BITS.store(left_eye_open.clamp(0.0, 1.0).to_bits(), Ordering::Relaxed); }
    if right_eye_open.is_finite() { FACE_RIGHT_EYE_BITS.store(right_eye_open.clamp(0.0, 1.0).to_bits(), Ordering::Relaxed); }
    if gaze_x.is_finite() { FACE_GAZE_X_BITS.store(gaze_x.clamp(-1.0, 1.0).to_bits(), Ordering::Relaxed); }
    if gaze_y.is_finite() { FACE_GAZE_Y_BITS.store(gaze_y.clamp(-1.0, 1.0).to_bits(), Ordering::Relaxed); }
    if mouth_open.is_finite() { FACE_MOUTH_BITS.store(mouth_open.clamp(0.0, 1.0).to_bits(), Ordering::Relaxed); }
    if mouth_form.is_finite() { FACE_MOUTH_FORM_BITS.store(mouth_form.clamp(-1.0, 1.0).to_bits(), Ordering::Relaxed); }
    if brow_left.is_finite() { FACE_BROW_LEFT_BITS.store(brow_left.clamp(-1.0, 1.0).to_bits(), Ordering::Relaxed); }
    if brow_right.is_finite() { FACE_BROW_RIGHT_BITS.store(brow_right.clamp(-1.0, 1.0).to_bits(), Ordering::Relaxed); }
    if eye_squint_left.is_finite() { FACE_EYE_SQUINT_LEFT_BITS.store(eye_squint_left.clamp(0.0, 1.0).to_bits(), Ordering::Relaxed); }
    if eye_squint_right.is_finite() { FACE_EYE_SQUINT_RIGHT_BITS.store(eye_squint_right.clamp(0.0, 1.0).to_bits(), Ordering::Relaxed); }
    if cheek_puff.is_finite() { FACE_CHEEK_PUFF_BITS.store(cheek_puff.clamp(0.0, 1.0).to_bits(), Ordering::Relaxed); }
    if smoothing.is_finite() { FACE_SMOOTHING_BITS.store(smoothing.clamp(0.0, 0.95).to_bits(), Ordering::Relaxed); }
    FACE_TRACKING_ACTIVE.store(enabled, Ordering::Relaxed);
    FACE_TRACK_SEQUENCE.fetch_add(1, Ordering::Release);
}

#[no_mangle]
pub extern "C" fn vtuber_engine_play_expression(path: *const c_char) {
    if path.is_null() { return; }
    let value = unsafe { CStr::from_ptr(path) }.to_string_lossy().into_owned();
    if value.trim().is_empty() { return; }
    if let Ok(mut pending) = ENGINE_COMMANDS.lock() {
        pending.push(EngineCommand::PlayExpression(PathBuf::from(value)));
    }
}

#[no_mangle]
pub extern "C" fn vtuber_engine_play_motion(path: *const c_char) {
    if path.is_null() { return; }
    let value = unsafe { CStr::from_ptr(path) }.to_string_lossy().into_owned();
    if value.trim().is_empty() { return; }
    if let Ok(mut pending) = ENGINE_COMMANDS.lock() {
        pending.push(EngineCommand::PlayMotion(PathBuf::from(value)));
    }
}

#[no_mangle]
pub extern "C" fn vtuber_engine_stop_expressions() {
    if let Ok(mut pending) = ENGINE_COMMANDS.lock() {
        pending.push(EngineCommand::StopExpressions);
    }
}

#[no_mangle]
pub extern "C" fn vtuber_engine_stop_motions() {
    if let Ok(mut pending) = ENGINE_COMMANDS.lock() {
        pending.push(EngineCommand::StopMotions);
    }
}

#[no_mangle]
pub extern "C" fn vtuber_engine_set_variant(path: *const c_char, enabled: bool) {
    if path.is_null() { return; }
    let value = unsafe { CStr::from_ptr(path) }.to_string_lossy().into_owned();
    if value.trim().is_empty() { return; }
    if let Ok(mut pending) = ENGINE_COMMANDS.lock() {
        pending.push(EngineCommand::SetVariant {
            path: PathBuf::from(value),
            enabled,
        });
    }
}

#[no_mangle]
pub extern "C" fn vtuber_engine_set_part_visibility(part_id: *const c_char, visible: bool) {
    if part_id.is_null() { return; }
    let id = unsafe { CStr::from_ptr(part_id) }.to_string_lossy().into_owned();
    if id.trim().is_empty() || id.len() > 128 { return; }
    if let Ok(mut pending) = ENGINE_COMMANDS.lock() {
        pending.push(EngineCommand::SetPartVisibility { id, visible });
    }
}

#[no_mangle]
pub extern "C" fn vtuber_engine_set_cache_directory(path: *const c_char) {
    if path.is_null() { return; }
    let value = unsafe { CStr::from_ptr(path) }.to_string_lossy().into_owned();
    if value.trim().is_empty() { return; }
    if let Ok(mut directory) = MODEL_CACHE_DIR.lock() {
        *directory = Some(PathBuf::from(value));
    }
}

#[no_mangle]
pub extern "C" fn vtuber_engine_set_texture_config(
    max_texture_side: u32, memory_budget_mb: u32, render_fps: u32, physics_fps: u32,
) {
    TEXTURE_SIDE.store(max_texture_side.clamp(128, 4096), Ordering::Relaxed);
    TEXTURE_BUDGET_MB.store(memory_budget_mb.clamp(8, 256), Ordering::Relaxed);
    RENDER_FPS.store(render_fps.clamp(10, 60), Ordering::Relaxed);
    PHYSICS_FPS.store(physics_fps.clamp(10, 60), Ordering::Relaxed);
}

/// Directory where the engine keeps `model-info.json` and per-model overrides.
#[no_mangle]
pub extern "C" fn vtuber_engine_set_state_directory(path: *const c_char) {
    let Some(value) = read_c_string(path) else { return; };
    let directory = PathBuf::from(value);
    let _ = fs::create_dir_all(&directory);
    *lock(&STATE_DIR) = Some(directory);
}

/// Sets gains, dead zone and inversion for one face channel (live, no restart).
#[no_mangle]
pub extern "C" fn vtuber_engine_set_channel_tuning(
    channel: u32,
    positive_gain: f32,
    negative_gain: f32,
    deadzone: f32,
    invert: bool,
) {
    let Some(settings) = CHANNEL_TUNING.get(channel as usize) else { return; };
    if positive_gain.is_finite() {
        settings[0].store(positive_gain.clamp(0.0, 4.0).to_bits(), Ordering::Relaxed);
    }
    if negative_gain.is_finite() {
        settings[1].store(negative_gain.clamp(0.0, 4.0).to_bits(), Ordering::Relaxed);
    }
    if deadzone.is_finite() {
        settings[2].store(deadzone.clamp(0.0, 0.5).to_bits(), Ordering::Relaxed);
    }
    let flag = if invert { 1.0_f32 } else { 0.0_f32 };
    settings[3].store(flag.to_bits(), Ordering::Relaxed);
}

/// Forces a part's opacity (0.0 hides it, 1.0 shows it); `enabled == false`
/// removes the override so the model's own value is used again.
#[no_mangle]
pub extern "C" fn vtuber_engine_set_part_opacity(id: *const c_char, value: f32, enabled: bool) {
    let Some(id) = read_c_string(id) else { return; };
    if !valid_override_id(&id) { return; }
    {
        let mut parts = lock(&PART_OVERRIDES);
        if enabled && value.is_finite() {
            parts.insert(id, value.clamp(0.0, 1.0));
        } else {
            parts.remove(&id);
        }
    }
    OVERRIDE_GENERATION.fetch_add(1, Ordering::AcqRel);
    OVERRIDES_DIRTY.store(true, Ordering::Relaxed);
}

/// Fixes a Cubism parameter to a value; `enabled == false` releases it.
#[no_mangle]
pub extern "C" fn vtuber_engine_set_parameter_override(id: *const c_char, value: f32, enabled: bool) {
    let Some(id) = read_c_string(id) else { return; };
    if !valid_override_id(&id) { return; }
    {
        let mut parameters = lock(&PARAMETER_OVERRIDES);
        if enabled && value.is_finite() {
            parameters.insert(id, value);
        } else {
            parameters.remove(&id);
        }
    }
    OVERRIDE_GENERATION.fetch_add(1, Ordering::AcqRel);
    OVERRIDES_DIRTY.store(true, Ordering::Relaxed);
}

#[no_mangle]
pub extern "C" fn vtuber_engine_clear_overrides() {
    lock(&PART_OVERRIDES).clear();
    lock(&PARAMETER_OVERRIDES).clear();
    OVERRIDE_GENERATION.fetch_add(1, Ordering::AcqRel);
    OVERRIDES_DIRTY.store(true, Ordering::Relaxed);
}
