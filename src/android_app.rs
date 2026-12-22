slint::include_modules!();

use std::cell::RefCell;
use std::collections::{HashMap, HashSet, VecDeque};
use std::path::PathBuf;
use std::rc::Rc;
use std::sync::mpsc::{Receiver, TryRecvError};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use slint::{Image, Model, ModelRc, SharedPixelBuffer, Timer, TimerMode, VecModel};

use crate::android_bridge::{self, BridgeEvent};
use crate::database::MediaDatabase;
use crate::library::parse_payload;
use crate::media::{self, MediaFilter, MediaItem, MediaKind, SortOrder};

const THUMBNAIL_SIZE: i32 = 192;
const THUMBNAIL_CONCURRENCY: usize = 12;
const THUMBNAILS_PER_TICK: usize = 3;
const INITIAL_THUMB_WINDOW: usize = 48;
const THUMB_PREFETCH_BEHIND: usize = 12;
const THUMB_PREFETCH_AHEAD: usize = 36;

#[unsafe(no_mangle)]
pub fn android_main(app: slint::android::AndroidApp) {
    if let Err(error) = run_gallery(app) {
        eprintln!("Zetilace Gallery could not start: {error}");
    }
}

struct AppState {
    db: Option<MediaDatabase>,
    receiver: Option<Receiver<BridgeEvent>>,
    library: Vec<MediaItem>,
    library_uris: HashSet<String>,
    displayed: Vec<MediaItem>,
    displayed_index: HashMap<String, usize>,
    model: Rc<VecModel<GalleryItem>>,
    album_model: Rc<VecModel<AlbumItem>>,
    thumbs: HashMap<String, Image>,
    thumb_queue: VecDeque<String>,
    thumb_requested: HashSet<String>,
    thumb_inflight: HashSet<String>,
    thumb_window: (usize, usize),
    backlog: VecDeque<BridgeEvent>,
    sort: SortOrder,
    gallery_filter: MediaFilter,
    query: String,
    access_state: i32,
    access_requested: bool,
    source: String,
    truncated: bool,
    loading: bool,
    dark_mode: bool,
    viewer_open: bool,
    viewer_index: usize,
    viewer_uri: Option<String>,
}

impl AppState {
    fn counts(&self) -> (usize, usize, usize, usize) {
        let mut photos = 0;
        let mut videos = 0;
        let mut gifs = 0;
        for item in &self.library {
            match item.kind {
                MediaKind::Photo => photos += 1,
                MediaKind::Video => videos += 1,
                MediaKind::Gif => gifs += 1,
            }
        }
        (self.library.len(), photos, videos, gifs)
    }

    fn update_window_counts(&self, window: &MainWindow) {
        let (total, photos, videos, gifs) = self.counts();
        window.set_total_count(total as i32);
        window.set_photo_count(photos as i32);
        window.set_video_count(videos as i32);
        window.set_gif_count(gifs as i32);
        window.set_visible_count(self.displayed.len() as i32);
        window.set_loading(self.loading);
        window.set_access_state(self.access_state);
        window.set_source(self.source.clone().into());
        window.set_truncated(self.truncated);
        window.set_dark_mode(self.dark_mode);
    }

    fn update_subtitle(&self, window: &MainWindow) {
        let tab = window.get_active_tab();
        let subtitle = if tab == 3 {
            "Make Zetilace Gallery yours.".to_string()
        } else if self.loading {
            "Refreshing your library…".to_string()
        } else if self.access_state == 0 {
            "Private, offline gallery".to_string()
        } else if tab == 1 {
            let query = self.query.to_lowercase();
            let albums: HashSet<&str> = self
                .library
                .iter()
                .filter(|item| query.is_empty() || item.album.to_lowercase().contains(&query))
                .map(|item| item.album.as_str())
                .collect();
            if albums.len() == 1 {
                "1 album".to_string()
            } else {
                format!("{} albums", albums.len())
            }
        } else if tab == 2 {
            let visible = self.displayed.len();
            let noun = if visible == 1 { "video" } else { "videos" };
            format!("{visible} {noun} · {}", sort_label(self.sort))
        } else {
            let total = self.library.len();
            if self.displayed.len() == total {
                format!("{} items · {}", self.displayed.len(), sort_label(self.sort))
            } else {
                format!(
                    "{} of {} items · {}",
                    self.displayed.len(),
                    total,
                    sort_label(self.sort)
                )
            }
        };
        window.set_subtitle(subtitle.into());
    }

    fn make_gallery_item(&self, item: &MediaItem, allow_thumbnail: bool) -> GalleryItem {
        let thumbnail = allow_thumbnail
            .then(|| self.thumbs.get(&item.uri).cloned())
            .flatten();
        GalleryItem {
            uri: item.uri.clone().into(),
            name: item.filename.clone().into(),
            album: item.album.clone().into(),
            kind: item.kind.as_str().into(),
            thumbnail: thumbnail.clone().unwrap_or_default(),
            has_thumb: thumbnail.is_some(),
            favorite: item.is_favorite,
            meta: build_meta(item).into(),
        }
    }

    fn rebuild_view(&mut self, window: &MainWindow) {
        let tab = window.get_active_tab();
        if tab == 3 {
            self.update_window_counts(window);
            self.update_subtitle(window);
            return;
        }

        if tab == 1 {
            let query = self.query.to_lowercase();
            let mut groups: HashMap<String, (usize, String, u8)> = HashMap::new();
            for item in &self.library {
                if !query.is_empty() && !item.album.to_lowercase().contains(&query) {
                    continue;
                }
                let entry = groups
                    .entry(item.album.clone())
                    .or_insert_with(|| (0, String::new(), 3));
                entry.0 += 1;
                let rank = match item.kind {
                    MediaKind::Photo => 0,
                    MediaKind::Gif => 1,
                    MediaKind::Video => 2,
                };
                if entry.1.is_empty() || rank < entry.2 {
                    entry.1 = item.uri.clone();
                    entry.2 = rank;
                }
            }
            let mut grouped: Vec<(String, usize, String)> = groups
                .into_iter()
                .map(|(name, (count, cover, _))| (name, count, cover))
                .collect();
            grouped.sort_by(|left, right| {
                right
                    .1
                    .cmp(&left.1)
                    .then_with(|| left.0.to_lowercase().cmp(&right.0.to_lowercase()))
                    .then_with(|| left.0.cmp(&right.0))
            });
            let albums: Vec<AlbumItem> = grouped
                .into_iter()
                .map(|(name, count, cover_uri)| {
                    let cover = self.thumbs.get(&cover_uri).cloned();
                    let has_cover = cover.is_some();
                    AlbumItem {
                        name: name.into(),
                        count: count as i32,
                        cover: cover.unwrap_or_default(),
                        has_cover,
                        cover_uri: cover_uri.into(),
                    }
                })
                .collect();
            self.album_model.set_vec(albums);
            window.set_albums(ModelRc::from(self.album_model.clone()));
            self.displayed.clear();
            self.displayed_index.clear();
            self.thumb_window = (0, 0);
            self.enqueue_thumbnails(window);
            self.update_window_counts(window);
            self.update_subtitle(window);
            return;
        }

        let filter = if tab == 2 {
            MediaFilter::Videos
        } else {
            self.gallery_filter
        };
        let results = media::filter_sort_search(&self.library, &self.query, filter, self.sort);
        self.displayed = results.into_iter().cloned().collect();
        self.displayed_index = self
            .displayed
            .iter()
            .enumerate()
            .map(|(index, item)| (item.uri.clone(), index))
            .collect();
        let window_end = self.displayed.len().min(INITIAL_THUMB_WINDOW);
        self.thumb_window = (0, window_end);
        let allowed: HashSet<&str> = self.displayed[..window_end]
            .iter()
            .map(|item| item.uri.as_str())
            .collect();
        self.thumbs.retain(|uri, _| allowed.contains(uri.as_str()));
        let rows: Vec<GalleryItem> = self
            .displayed
            .iter()
            .enumerate()
            .map(|(index, item)| self.make_gallery_item(item, index < window_end))
            .collect();
        self.model.set_vec(rows);
        window.set_items(ModelRc::from(self.model.clone()));
        self.thumb_queue.clear();
        self.thumb_requested.clear();
        self.enqueue_thumbnails(window);
        self.update_window_counts(window);
        self.update_subtitle(window);
    }

    fn thumbnail_in_window(&self, uri: &str) -> bool {
        if self.displayed.is_empty() {
            return (0..self.album_model.row_count()).any(|row| {
                self.album_model
                    .row_data(row)
                    .is_some_and(|album| album.cover_uri.as_str() == uri)
            });
        }
        let (start, end) = self.thumb_window;
        self.displayed
            .get(start..end.min(self.displayed.len()))
            .is_some_and(|slice| slice.iter().any(|item| item.uri == uri))
    }

    fn set_thumb_window(&mut self, window: &MainWindow, start: i32, end: i32) {
        let tab = window.get_active_tab();
        if tab == 1 || tab == 3 {
            return;
        }
        let len = self.displayed.len();
        if len == 0 {
            return;
        }
        let start = (start.max(0) as usize)
            .saturating_sub(THUMB_PREFETCH_BEHIND)
            .min(len);
        let end = (end.max(0) as usize)
            .saturating_add(THUMB_PREFETCH_AHEAD)
            .min(len);
        if start >= end || self.thumb_window == (start, end) {
            return;
        }
        let previous = self.thumb_window;
        self.thumb_window = (start, end);

        let model = self.model.clone();
        let update_end = previous.1.max(end).min(model.row_count());
        let update_start = previous.0.min(start).min(update_end);
        for index in update_start..update_end {
            let Some(mut row) = model.row_data(index) else {
                continue;
            };
            if index >= start && index < end {
                if !row.has_thumb {
                    if let Some(image) = self.thumbs.get(row.uri.as_str()).cloned() {
                        row.thumbnail = image;
                        row.has_thumb = true;
                        model.set_row_data(index, row);
                    }
                }
            } else {
                if let Some(uri) = self.displayed.get(index).map(|item| item.uri.clone()) {
                    self.thumbs.remove(&uri);
                    self.thumb_requested.remove(&uri);
                }
                if row.has_thumb {
                    row.thumbnail = Image::default();
                    row.has_thumb = false;
                    model.set_row_data(index, row);
                }
            }
        }

        self.thumb_queue.clear();
        self.thumb_requested.clear();
        for index in start..end {
            if let Some(item) = self.displayed.get(index) {
                if !self.thumbs.contains_key(&item.uri) {
                    self.thumb_requested.insert(item.uri.clone());
                    self.thumb_queue.push_back(item.uri.clone());
                }
            }
        }
        self.pump_thumbnails();
    }

    fn enqueue_thumbnails(&mut self, window: &MainWindow) {
        let tab = window.get_active_tab();
        let mut uris = Vec::new();
        if tab == 1 {
            for row in 0..self.album_model.row_count() {
                if let Some(album) = self.album_model.row_data(row) {
                    let uri = album.cover_uri.to_string();
                    if !uri.is_empty() {
                        uris.push(uri);
                    }
                }
            }
        } else {
            let (start, end) = self.thumb_window;
            let end = end.min(self.displayed.len());
            for item in &self.displayed[start.min(end)..end] {
                uris.push(item.uri.clone());
            }
        }
        for uri in uris {
            if self.thumbs.contains_key(&uri) || self.thumb_requested.contains(&uri) {
                continue;
            }
            self.thumb_requested.insert(uri.clone());
            self.thumb_queue.push_back(uri);
        }
    }

    fn pump_thumbnails(&mut self) {
        if self.receiver.is_none() {
            return;
        }
        let mut batch = Vec::new();
        while batch.len() < THUMBNAIL_CONCURRENCY
            && self.thumb_inflight.len() + batch.len() < THUMBNAIL_CONCURRENCY
        {
            let Some(uri) = self.thumb_queue.pop_front() else {
                break;
            };
            if self.thumbs.contains_key(&uri) {
                continue;
            }
            self.thumb_inflight.insert(uri.clone());
            batch.push(uri);
        }
        if !batch.is_empty() {
            android_bridge::load_thumbnails(&batch, THUMBNAIL_SIZE);
        }
    }

    fn handle_thumbnail(&mut self, uri: String, bytes: Vec<u8>) {
        let was_in_flight = self.thumb_inflight.remove(&uri);
        if !was_in_flight && !self.thumb_requested.contains(&uri) {
            return;
        }
        if !self.library_uris.contains(&uri) || !self.thumbnail_in_window(&uri) {
            return;
        }
        let Some(image) = decode_image(&bytes) else {
            return;
        };
        self.thumbs.insert(uri.clone(), image.clone());

        if let Some(&row) = self.displayed_index.get(&uri) {
            if let Some(mut item) = self.model.row_data(row) {
                if !item.has_thumb {
                    item.thumbnail = image.clone();
                    item.has_thumb = true;
                    self.model.set_row_data(row, item);
                }
            }
        }

        let album_model = self.album_model.clone();
        for row in 0..album_model.row_count() {
            if let Some(mut album) = album_model.row_data(row) {
                if album.cover_uri.as_str() == uri.as_str() && !album.has_cover {
                    album.cover = image.clone();
                    album.has_cover = true;
                    album_model.set_row_data(row, album);
                }
            }
        }
    }

    fn apply_payload(&mut self, window: &MainWindow, json: &str) {
        self.loading = false;
        let payload = match parse_payload(json) {
            Ok(payload) => payload,
            Err(error) => {
                set_notice(
                    window,
                    &format!("Couldn't read the media library: {error}"),
                    3,
                );
                self.update_window_counts(window);
                self.update_subtitle(window);
                return;
            }
        };
        let state_code = payload.state;
        let source = payload.source.clone();
        let truncated = payload.truncated;
        let error = payload.error.clone();
        let mut items = payload.into_media_items();

        if let Some(db) = self.db.as_ref() {
            if let Ok(favorites) = db.list("", MediaFilter::Favorites, SortOrder::Newest) {
                let favorite_ids: HashSet<String> =
                    favorites.into_iter().map(|item| item.id).collect();
                for item in &mut items {
                    item.is_favorite = favorite_ids.contains(&item.id);
                }
            }
        }
        if let Some(db) = self.db.as_mut() {
            if !items.is_empty() {
                let _ = db.upsert_batch(&items);
            }
            if (state_code == 1 || state_code == 3)
                && !source.is_empty()
                && source != "none"
                && !truncated
            {
                let present_ids: Vec<String> = items.iter().map(|item| item.id.clone()).collect();
                let _ = db.reconcile_source(&source, &present_ids);
            }
        }

        self.access_state = state_code;
        self.source = source;
        let access_requested = std::mem::take(&mut self.access_requested);
        self.truncated = truncated;
        self.library_uris = items.iter().map(|item| item.uri.clone()).collect();
        self.library = items;
        {
            let uris = &self.library_uris;
            self.thumbs.retain(|uri, _| uris.contains(uri));
        }
        self.thumb_queue.clear();
        self.thumb_requested.clear();
        self.thumb_inflight.clear();
        self.displayed.clear();
        self.displayed_index.clear();
        self.thumb_window = (0, 0);

        if self.viewer_open
            && self
                .viewer_uri
                .as_deref()
                .is_some_and(|uri| !self.library_uris.contains(uri))
        {
            self.close_viewer(window);
        }

        if let Some(error) = error {
            set_notice(window, &format!("Couldn't load media: {error}"), 3);
        } else if truncated {
            set_notice(
                window,
                "Showing the first 5,000 items. Choose a folder to browse a larger collection.",
                2,
            );
        } else if state_code == 0 && access_requested {
            set_notice(
                window,
                "Media access wasn't granted. Try again, open app settings, or choose a folder.",
                2,
            );
        } else {
            set_notice(window, "", 0);
        }
        self.rebuild_view(window);
    }

    fn open_viewer_item(&mut self, window: &MainWindow, index: usize) {
        let Some(item) = self.displayed.get(index).cloned() else {
            return;
        };
        self.viewer_open = true;
        self.viewer_index = index;
        self.viewer_uri = Some(item.uri.clone());
        window.set_viewer_open(true);
        window.set_viewer_name(item.filename.clone().into());
        window.set_viewer_album(format!("{} · {}", item.album, kind_label(item.kind)).into());
        window.set_viewer_meta(build_meta(&item).into());
        window.set_viewer_kind(item.kind.as_str().into());
        window.set_viewer_favorite(item.is_favorite);
        window.set_viewer_index(index as i32);
        window.set_viewer_total(self.displayed.len() as i32);
        window.set_viewer_position(format!("{} of {}", index + 1, self.displayed.len()).into());
        window.set_viewer_error("".into());
        window.set_viewer_loading(true);
        if let Some(thumbnail) = self.thumbs.get(&item.uri).cloned() {
            window.set_viewer_image(thumbnail);
            window.set_viewer_has_image(true);
        } else {
            window.set_viewer_image(Image::default());
            window.set_viewer_has_image(false);
        }
        android_bridge::load_preview(&item.uri);
    }

    fn close_viewer(&mut self, window: &MainWindow) {
        self.viewer_open = false;
        self.viewer_index = 0;
        self.viewer_uri = None;
        window.set_viewer_open(false);
        window.set_viewer_loading(false);
        window.set_viewer_has_image(false);
        window.set_viewer_image(Image::default());
        window.set_viewer_error("".into());
    }

    fn handle_preview(&mut self, window: &MainWindow, uri: String, bytes: Vec<u8>) {
        if !self.viewer_open || self.viewer_uri.as_deref() != Some(uri.as_str()) {
            return;
        }
        match decode_image(&bytes) {
            Some(image) => {
                window.set_viewer_image(image);
                window.set_viewer_has_image(true);
                window.set_viewer_loading(false);
                window.set_viewer_error("".into());
            }
            None => {
                window.set_viewer_loading(false);
                if !window.get_viewer_has_image() {
                    window.set_viewer_error("This preview couldn't be decoded.".into());
                }
            }
        }
    }

    fn handle_preview_failed(&mut self, window: &MainWindow, uri: String, message: String) {
        if !self.viewer_open || self.viewer_uri.as_deref() != Some(uri.as_str()) {
            return;
        }
        window.set_viewer_loading(false);
        if !window.get_viewer_has_image() {
            let message = if message.trim().is_empty() {
                "Preview is not available for this item".to_string()
            } else {
                message
            };
            window.set_viewer_error(message.into());
        }
    }

    fn toggle_favorite(&mut self, window: &MainWindow) {
        let Some(uri) = self.viewer_uri.clone() else {
            return;
        };
        let Some(position) = self.library.iter().position(|item| item.uri == uri) else {
            return;
        };
        let item_id = self.library[position].id.clone();
        let favorite = !self.library[position].is_favorite;
        self.library[position].is_favorite = favorite;
        if let Some(item) = self.displayed.iter_mut().find(|item| item.uri == uri) {
            item.is_favorite = favorite;
        }
        if let Some(db) = self.db.as_ref() {
            let _ = db.set_favorite(&item_id, favorite);
        }
        window.set_viewer_favorite(favorite);

        if let Some(&row) = self.displayed_index.get(&uri) {
            if let Some(mut item) = self.model.row_data(row) {
                item.favorite = favorite;
                self.model.set_row_data(row, item);
            }
        }
    }
}

fn run_gallery(app: slint::android::AndroidApp) -> Result<(), Box<dyn std::error::Error>> {
    let data_dir = app.internal_data_path();
    let bridge_result = android_bridge::init(&app);
    slint::android::init(app)?;

    let window = MainWindow::new()?;
    let model = Rc::new(VecModel::from(Vec::new()));
    let album_model = Rc::new(VecModel::from(Vec::new()));
    window.set_items(ModelRc::from(model.clone()));
    window.set_albums(ModelRc::from(album_model.clone()));

    let db = open_database(data_dir);
    let dark_mode = db
        .as_ref()
        .and_then(|db| db.get_setting("theme").ok().flatten())
        .is_some_and(|value| value == "dark");
    let sort = db
        .as_ref()
        .and_then(|db| db.get_setting("sort").ok().flatten())
        .map(|value| SortOrder::parse(&value))
        .unwrap_or(SortOrder::Newest);
    window.global::<GalleryTheme>().set_dark(dark_mode);
    window.set_dark_mode(dark_mode);

    let (receiver, bridge_error) = match bridge_result {
        Ok(receiver) => (Some(receiver), None),
        Err(error) => (None, Some(error)),
    };
    let loading = receiver.is_some();
    let state = Rc::new(RefCell::new(AppState {
        db,
        receiver,
        library: Vec::new(),
        library_uris: HashSet::new(),
        displayed: Vec::new(),
        displayed_index: HashMap::new(),
        model,
        album_model,
        thumbs: HashMap::new(),
        thumb_queue: VecDeque::new(),
        thumb_requested: HashSet::new(),
        thumb_inflight: HashSet::new(),
        thumb_window: (0, 0),
        backlog: VecDeque::new(),
        sort,
        gallery_filter: MediaFilter::All,
        query: String::new(),
        access_state: 0,
        access_requested: false,
        source: "none".to_string(),
        truncated: false,
        loading,
        dark_mode,
        viewer_open: false,
        viewer_index: 0,
        viewer_uri: None,
    }));

    if let Some(error) = bridge_error {
        set_notice(
            &window,
            &format!("Android media bridge is unavailable: {error}"),
            3,
        );
    }
    state.borrow_mut().rebuild_view(&window);

    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_navigate(move |tab| {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let tab = tab.clamp(0, 3);
            let mut state = state.borrow_mut();
            window.set_active_tab(tab);
            state.query.clear();
            window.set_query("".into());
            set_notice(&window, "", 0);
            state.rebuild_view(&window);
        });
    }
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_search_changed(move |query| {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let mut state = state.borrow_mut();
            state.query = query.to_string();
            state.rebuild_view(&window);
        });
    }
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_clear_search_clicked(move || {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let mut state = state.borrow_mut();
            state.query.clear();
            window.set_query("".into());
            state.rebuild_view(&window);
        });
    }
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_filter_changed(move |filter| {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let filter = filter.clamp(0, 4);
            let mut state = state.borrow_mut();
            state.gallery_filter = match filter {
                1 => MediaFilter::Photos,
                2 => MediaFilter::Videos,
                3 => MediaFilter::Gifs,
                4 => MediaFilter::Favorites,
                _ => MediaFilter::All,
            };
            window.set_active_filter(filter);
            state.rebuild_view(&window);
        });
    }
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_sort_clicked(move || {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let mut state = state.borrow_mut();
            let next = state.sort.next();
            state.sort = next;
            if let Some(db) = state.db.as_ref() {
                let _ = db.set_setting("sort", next.as_str());
            }
            set_notice(&window, &format!("Sorted by {}", sort_label(next)), 0);
            state.rebuild_view(&window);
        });
    }
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_refresh_clicked(move || {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let mut state = state.borrow_mut();
            if state.receiver.is_none() {
                set_notice(&window, "Android media bridge is unavailable.", 3);
                return;
            }
            state.loading = true;
            set_notice(&window, "", 0);
            state.update_window_counts(&window);
            state.update_subtitle(&window);
            android_bridge::refresh();
        });
    }
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_allow_access_clicked(move || {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let mut state = state.borrow_mut();
            if state.receiver.is_none() {
                set_notice(&window, "Android media bridge is unavailable.", 3);
                return;
            }
            state.loading = true;
            state.access_requested = true;
            set_notice(&window, "", 0);
            state.update_window_counts(&window);
            state.update_subtitle(&window);
            android_bridge::request_permissions();
        });
    }
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_choose_folder_clicked(move || {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let state = state.borrow();
            if state.receiver.is_none() {
                set_notice(&window, "Android media bridge is unavailable.", 3);
                return;
            }
            set_notice(&window, "", 0);
            android_bridge::open_folder_picker();
        });
    }
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_open_settings_clicked(move || {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let state = state.borrow();
            if state.receiver.is_none() {
                set_notice(&window, "Android media bridge is unavailable.", 3);
                return;
            }
            android_bridge::open_settings();
        });
    }
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_clear_folder_clicked(move || {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let mut state = state.borrow_mut();
            if state.receiver.is_none() {
                set_notice(&window, "Android media bridge is unavailable.", 3);
                return;
            }
            state.loading = true;
            set_notice(&window, "", 0);
            state.update_window_counts(&window);
            state.update_subtitle(&window);
            android_bridge::clear_folder();
        });
    }
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_clear_cache_clicked(move || {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let mut state = state.borrow_mut();
            state.thumbs.clear();
            state.thumb_queue.clear();
            state.thumb_requested.clear();
            state.thumb_inflight.clear();
            state.rebuild_view(&window);
            set_notice(
                &window,
                "Thumbnail cache cleared. Previews will reload as you browse.",
                1,
            );
        });
    }
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_theme_clicked(move || {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let mut state = state.borrow_mut();
            let dark = !state.dark_mode;
            state.dark_mode = dark;
            window.global::<GalleryTheme>().set_dark(dark);
            window.set_dark_mode(dark);
            if let Some(db) = state.db.as_ref() {
                let _ = db.set_setting("theme", if dark { "dark" } else { "light" });
            }
        });
    }
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_open_item(move |index| {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let mut state = state.borrow_mut();
            state.open_viewer_item(&window, index.max(0) as usize);
        });
    }
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_open_album(move |name| {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let mut state = state.borrow_mut();
            state.query = name.to_string();
            window.set_query(name);
            window.set_active_tab(0);
            window.set_active_filter(0);
            state.gallery_filter = MediaFilter::All;
            set_notice(&window, "", 0);
            state.rebuild_view(&window);
        });
    }
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_close_viewer(move || {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let mut state = state.borrow_mut();
            state.close_viewer(&window);
            state.rebuild_view(&window);
        });
    }
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_viewer_prev(move || {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let mut state = state.borrow_mut();
            if state.viewer_index > 0 {
                let index = state.viewer_index - 1;
                state.open_viewer_item(&window, index);
            }
        });
    }
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_viewer_next(move || {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let mut state = state.borrow_mut();
            let index = state.viewer_index + 1;
            if index < state.displayed.len() {
                state.open_viewer_item(&window, index);
            }
        });
    }
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_visible_range_changed(move |start, end| {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let Ok(mut state) = state.try_borrow_mut() else {
                return;
            };
            state.set_thumb_window(&window, start, end);
        });
    }
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        window.on_viewer_favorite_clicked(move || {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let mut state = state.borrow_mut();
            state.toggle_favorite(&window);
        });
    }

    let timer = Timer::default();
    {
        let weak = window.as_weak();
        let state = Rc::clone(&state);
        timer.start(TimerMode::Repeated, Duration::from_millis(50), move || {
            let Some(window) = weak.upgrade() else {
                return;
            };
            let mut state = state.borrow_mut();
            let mut thumbnails_decoded = 0usize;
            loop {
                let event = if let Some(event) = state.backlog.pop_front() {
                    event
                } else if let Some(receiver) = state.receiver.as_ref() {
                    match receiver.try_recv() {
                        Ok(event) => event,
                        Err(TryRecvError::Empty | TryRecvError::Disconnected) => break,
                    }
                } else {
                    break;
                };
                match event {
                    BridgeEvent::Library(json) => state.apply_payload(&window, &json),
                    BridgeEvent::Thumbnail { uri, bytes } => {
                        if thumbnails_decoded >= THUMBNAILS_PER_TICK {
                            state
                                .backlog
                                .push_back(BridgeEvent::Thumbnail { uri, bytes });
                            break;
                        }
                        thumbnails_decoded += 1;
                        state.handle_thumbnail(uri, bytes);
                    }
                    BridgeEvent::ThumbnailFailed { uri } => {
                        state.thumb_inflight.remove(&uri);
                    }
                    BridgeEvent::Preview { uri, bytes } => {
                        state.handle_preview(&window, uri, bytes)
                    }
                    BridgeEvent::PreviewFailed { uri, message } => {
                        state.handle_preview_failed(&window, uri, message)
                    }
                }
            }
            state.pump_thumbnails();
        });
    }

    if state.borrow().receiver.is_some() {
        android_bridge::refresh();
    }

    window.run()?;
    drop(timer);
    Ok(())
}

fn open_database(data_dir: Option<PathBuf>) -> Option<MediaDatabase> {
    if let Some(dir) = data_dir {
        let _ = std::fs::create_dir_all(&dir);
        let path = dir.join("gallery.db");
        match MediaDatabase::open(&path) {
            Ok(database) => return Some(database),
            Err(error) => eprintln!("Could not open gallery database: {error}"),
        }
    }
    MediaDatabase::in_memory().ok()
}

fn set_notice(window: &MainWindow, text: &str, level: i32) {
    window.set_notice(text.into());
    window.set_notice_level(level);
}

fn decode_image(bytes: &[u8]) -> Option<Image> {
    let decoded = image::load_from_memory(bytes).ok()?;
    let rgba = decoded.to_rgba8();
    let (width, height) = rgba.dimensions();
    if width == 0 || height == 0 {
        return None;
    }
    let buffer =
        SharedPixelBuffer::<slint::Rgba8Pixel>::clone_from_slice(rgba.as_raw(), width, height);
    Some(Image::from_rgba8(buffer))
}

fn sort_label(sort: SortOrder) -> &'static str {
    match sort {
        SortOrder::Newest => "Newest first",
        SortOrder::Oldest => "Oldest first",
        SortOrder::NameAscending => "Name A–Z",
        SortOrder::NameDescending => "Name Z–A",
        SortOrder::Largest => "Largest first",
        SortOrder::Smallest => "Smallest first",
    }
}

fn kind_label(kind: MediaKind) -> &'static str {
    match kind {
        MediaKind::Photo => "Photo",
        MediaKind::Video => "Video",
        MediaKind::Gif => "GIF",
    }
}

fn build_meta(item: &MediaItem) -> String {
    let mut parts = Vec::new();
    match item.kind {
        MediaKind::Photo => {}
        MediaKind::Video => parts.push("Video".to_string()),
        MediaKind::Gif => parts.push("GIF".to_string()),
    }
    if let (Some(width), Some(height)) = (item.width, item.height) {
        parts.push(format!("{width} × {height}"));
    }
    if item.file_size > 0 {
        parts.push(format_size(item.file_size));
    }
    if item.date_added > 0 {
        let date = format_date(item.date_added);
        if !date.is_empty() {
            parts.push(date);
        }
    }
    if parts.is_empty() {
        "No details available".to_string()
    } else {
        parts.join(" · ")
    }
}

fn format_size(bytes: u64) -> String {
    const KB: u64 = 1024;
    const MB: u64 = KB * 1024;
    if bytes >= MB {
        format!("{:.1} MB", bytes as f64 / MB as f64)
    } else if bytes >= KB {
        format!("{} KB", bytes / KB)
    } else {
        format!("{bytes} B")
    }
}

fn format_date(seconds: i64) -> String {
    if seconds <= 0 {
        return String::new();
    }
    let (year, month, day) = civil_from_days(seconds.div_euclid(86_400));
    format!("{year:04}-{month:02}-{day:02}")
}

fn civil_from_days(days: i64) -> (i64, u32, u32) {
    let z = days + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let year = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let day = doy - (153 * mp + 2) / 5 + 1;
    let month = if mp < 10 { mp + 3 } else { mp - 9 };
    (
        if month <= 2 { year + 1 } else { year },
        month as u32,
        day as u32,
    )
}

#[allow(dead_code)]
fn unix_now_seconds() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|duration| duration.as_secs() as i64)
        .unwrap_or(0)
}
