// GlassBrowser experimental GPU frame tap.
// SPDX-License-Identifier: LGPL-2.1-or-later
// No CPU pixel mapping. The source remains reserved until the GL work finishes.
#pragma once
#include <android/hardware_buffer.h>
#include <functional>
#include <memory>

namespace GlassGpu {
using Buffer = std::shared_ptr<AHardwareBuffer>;
using Done = std::function<void(Buffer)>;

// One outstanding copy globally. Completion is always marshalled back onto
// WPE's browser/UI loop. False means no work was enqueued; the caller keeps
// its ordinary WPE buffer lifetime in that case.
bool submit(AHardwareBuffer* source, int acquireFence, Done done);
}
