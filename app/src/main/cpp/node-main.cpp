#include <node.h>

static_assert(NODE_VERSION_AT_LEAST(24, 22, 3),
    "Android Node SDK is out of date. Run scripts/fetch-node.ps1 before building.");

// Installed in nativeLibraryDir so Android permits executing this child.
int main(int argc, char** argv) {
    return node::Start(argc, argv);
}
