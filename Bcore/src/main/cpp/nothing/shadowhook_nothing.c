// Patch 46: dummy library for shadowhook's soinfo-layout scan.
// sh_linker_init() (third_party/shadowhook/sh_linker.c, function
// sh_linker_hook_call_ctors_dtors) dlopens "libshadowhook_nothing.so"
// to trigger soinfo::call_constructors() on a freshly loaded lib and
// scan its soinfo layout; without this lib the dlopen fails and
// shadowhook_init dies with 12 (INIT_LINKER). The scan hook intercepts
// call_constructors() itself (shadowhook_proxy_android_linker_soinfo_
// call_constructors), so this lib needs no constructors, no JNI_OnLoad
// and no symbols at all -- deliberately empty. NOT upstream code: this
// file is ours, built by the CMake target below. Kept in its own
// subdir so aux_source_directory(./) in CMakeLists.txt does not also
// compile it into libblackbox.so.
