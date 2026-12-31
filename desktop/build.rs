use std::{env, fs, path::PathBuf};
fn main() -> std::io::Result<()> {
    println!("cargo:rerun-if-changed=../docs/brand.png");
    let png = include_bytes!("../docs/brand.png");
    // ICO stores a PNG directly. Use the Android project's original 240 px artwork.
    let mut icon = vec![0, 0, 1, 0, 1, 0, png[19], png[23], 0, 0, 1, 0, 32, 0];
    icon.extend((png.len() as u32).to_le_bytes());
    icon.extend(22u32.to_le_bytes());
    icon.extend(png);
    let path = PathBuf::from(env::var_os("OUT_DIR").unwrap()).join("NikonLink.ico");
    fs::write(&path, icon)?;
    winresource::WindowsResource::new()
        .set_icon(path.to_str().unwrap())
        .set("ProductName", "NikonLink")
        .set("FileDescription", "NikonLink Desktop")
        .set("OriginalFilename", "NikonLink.exe")
        .compile()
}
