fn main() {
    println!("cargo:rerun-if-changed=src/ui/app.slint");
    println!("cargo:rerun-if-changed=src/ui/theme.slint");
    println!("cargo:rerun-if-changed=src/ui/icons");
    slint_build::compile("src/ui/app.slint").expect("Slint UI compilation failed");
}
