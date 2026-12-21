fn main() {
    println!("cargo:rerun-if-changed=src/ui/app.slint");
    println!("cargo:rerun-if-changed=src/ui/theme.slint");
    slint_build::compile("src/ui/app.slint").expect("Slint UI compilation failed");
}
