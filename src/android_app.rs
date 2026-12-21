slint::include_modules!();

use std::cell::Cell;
use std::rc::Rc;

use crate::media::SortOrder;

#[unsafe(no_mangle)]
pub fn android_main(app: slint::android::AndroidApp) {
    if let Err(error) = run_gallery(app) {
        eprintln!("Zetilace Gallery could not start: {error}");
    }
}

fn run_gallery(app: slint::android::AndroidApp) -> Result<(), Box<dyn std::error::Error>> {
    slint::android::init(app)?;
    let window = MainWindow::new()?;

    let sort_order = Rc::new(Cell::new(SortOrder::Newest));
    let dark_mode = Rc::new(Cell::new(false));

    {
        let weak = window.as_weak();
        window.on_navigate(move |tab| {
            if let Some(window) = weak.upgrade() {
                window.set_active_tab(tab.clamp(0, 3));
                window.set_notice("".into());
                if tab == 2 {
                    window.set_active_filter(2);
                }
            }
        });
    }
    {
        let weak = window.as_weak();
        window.on_search_changed(move |query| {
            if let Some(window) = weak.upgrade() {
                window.set_notice(
                    if query.trim().is_empty() {
                        ""
                    } else {
                        "Search is ready; connect a media folder to see matching files."
                    }
                    .into(),
                );
            }
        });
    }
    {
        let weak = window.as_weak();
        window.on_filter_changed(move |filter| {
            if let Some(window) = weak.upgrade() {
                window.set_active_filter(filter.clamp(0, 3));
                window.set_notice("Filters apply as soon as your local library is indexed.".into());
            }
        });
    }
    {
        let weak = window.as_weak();
        let sort_order = Rc::clone(&sort_order);
        window.on_sort_clicked(move || {
            let next = sort_order.get().next();
            sort_order.set(next);
            if let Some(window) = weak.upgrade() {
                let label = match next {
                    SortOrder::Newest => "Newest first",
                    SortOrder::Oldest => "Oldest first",
                    SortOrder::NameAscending => "Name A–Z",
                    SortOrder::NameDescending => "Name Z–A",
                    SortOrder::Largest => "Largest first",
                    SortOrder::Smallest => "Smallest first",
                };
                window.set_notice(format!("Sort order: {label}").into());
            }
        });
    }
    {
        let weak = window.as_weak();
        window.on_refresh_clicked(move || {
            if let Some(window) = weak.upgrade() {
                window.set_notice("Library refresh needs the Android media-provider bridge, which is not included yet.".into());
            }
        });
    }
    {
        let weak = window.as_weak();
        let dark_mode = Rc::clone(&dark_mode);
        window.on_theme_clicked(move || {
            let value = !dark_mode.get();
            dark_mode.set(value);
            if let Some(window) = weak.upgrade() {
                window.set_dark_mode(value);
                window.global::<GalleryTheme>().set_dark(value);
                window.set_notice(
                    if value {
                        "Dark appearance enabled."
                    } else {
                        "Light appearance enabled."
                    }
                    .into(),
                );
            }
        });
    }
    {
        let weak = window.as_weak();
        window.on_import_clicked(move || {
            if let Some(window) = weak.upgrade() {
                window.set_notice(
                    "Folder access is not available until the Android SAF integration is added."
                        .into(),
                );
            }
        });
    }
    {
        let weak = window.as_weak();
        window.on_clear_cache_clicked(move || {
            if let Some(window) = weak.upgrade() {
                window.set_notice("No thumbnails are cached yet.".into());
            }
        });
    }

    window.run()?;
    Ok(())
}
