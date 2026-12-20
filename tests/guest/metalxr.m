// SPDX-License-Identifier: GPL-3.0-or-later

// App Library flattens the blurred backdrop into a b3a8 IOSurface. Its XR10 texture
// (Metal format 550, as in reims-vgpu's rt_platform/buffer.rs) spans two planes.
// Check the alpha bytes both through a live R8 view and after releasing the textures.
//   scripts/test-gpu.sh /usr/local/bin/metalxr
#import <Foundation/Foundation.h>
#import <IOSurface/IOSurfaceRef.h>
#import <Metal/Metal.h>
#include <stdio.h>

enum { W = 117, H = 83, Row = 256 };

static NSDictionary *plane(int bytes) {
  return @{(id)kIOSurfacePlaneWidth: @(W), (id)kIOSurfacePlaneHeight: @(H),
           (id)kIOSurfacePlaneBytesPerElement: @(bytes)};
}

static int check(const uint8_t *bytes, size_t row, uint8_t expected, const char *where) {
  if (!bytes || row < W) return 1;
  for (int y = 0; y < H; ++y)
    for (int x = 0; x < W; ++x)
      if (bytes[y * row + x] != expected) {
        printf("metalxr: %s at %d,%d got %u expected %u\n", where, x, y, bytes[y * row + x], expected);
        return 1;
      }
  return 0;
}

enum Case { Released, Live, PlaneSizes, UnknownUsage };

static int render(IOSurfaceRef surface, enum Case test) {
  BOOL alias = test == Live || test == PlaneSizes;
  @autoreleasepool {
    id<MTLDevice> device = MTLCreateSystemDefaultDevice();
    id<MTLCommandQueue> queue = [device newCommandQueue];
    MTLTextureDescriptor *desc = [MTLTextureDescriptor texture2DDescriptorWithPixelFormat:MTLPixelFormatR8Unorm
                                                                                  width:W height:H mipmapped:NO];
    desc.storageMode = MTLStorageModePrivate;
    desc.usage = MTLTextureUsageShaderRead;
    id<MTLTexture> alpha = alias ? [device newTextureWithDescriptor:desc iosurface:surface plane:1] : nil;
    desc.pixelFormat = (MTLPixelFormat)550;
    desc.usage = test == UnknownUsage ? MTLTextureUsageUnknown
                                      : MTLTextureUsageShaderRead | MTLTextureUsageRenderTarget;
    id<MTLTexture> color = [device newTextureWithDescriptor:desc iosurface:surface plane:0];
    id<MTLBuffer> out = [device newBufferWithLength:Row * H options:MTLResourceStorageModeShared];
    if (!queue || !color || (alias && (!alpha || !out))) return 1;
    for (int i = 0; i < (alias ? 3 : 1); ++i) {
      id<MTLCommandBuffer> cb = [queue commandBuffer];
      MTLRenderPassDescriptor *pass = [MTLRenderPassDescriptor renderPassDescriptor];
      pass.colorAttachments[0].texture = color;
      pass.colorAttachments[0].loadAction = MTLLoadActionClear;
      pass.colorAttachments[0].clearColor = MTLClearColorMake(1, 0, 0, i == 1 ? 0 : 1);
      pass.colorAttachments[0].storeAction = MTLStoreActionStore;
      id<MTLRenderCommandEncoder> enc = [cb renderCommandEncoderWithDescriptor:pass];
      if (!enc) return 1;
      [enc endEncoding];
      if (alias) {
        id<MTLBlitCommandEncoder> blit = [cb blitCommandEncoder];
        if (!blit) return 1;
        [blit copyFromTexture:alpha sourceSlice:0 sourceLevel:0 sourceOrigin:MTLOriginMake(0, 0, 0)
                   sourceSize:MTLSizeMake(W, H, 1) toBuffer:out destinationOffset:0
        destinationBytesPerRow:Row destinationBytesPerImage:Row * H];
        [blit endEncoding];
      }
      [cb commit];
      [cb waitUntilCompleted];
      if (cb.status != MTLCommandBufferStatusCompleted) return 1;
      if (alias && check(out.contents, Row, i == 1 ? 0 : 255, "R8")) return 1;
    }
  }
  return 0;
}

static int run(enum Case test) {
  NSMutableDictionary *props = [@{(id)kIOSurfacePixelFormat: @(0x62336138),
                                  (id)kIOSurfacePlaneInfo: @[plane(4), plane(1)]} mutableCopy];
  if (test != PlaneSizes) {
    props[(id)kIOSurfaceWidth] = @(W);
    props[(id)kIOSurfaceHeight] = @(H);
  }
  IOSurfaceRef surface = IOSurfaceCreate((__bridge CFDictionaryRef)props);
  if (!surface) return 1;
  int failed = render(surface, test);
  if (!failed && !IOSurfaceLock(surface, kIOSurfaceLockReadOnly, NULL)) {
    if (test == UnknownUsage) {
      // Unknown includes ShaderWrite, so it still uses the storage image.
      // Check the colour write reached the surface, even with a proxy texture.
      const uint32_t *rgb = IOSurfaceGetBaseAddressOfPlane(surface, 0);
      failed = !rgb || !rgb[0];
    } else {
      failed = check(IOSurfaceGetBaseAddressOfPlane(surface, 1), IOSurfaceGetBytesPerRowOfPlane(surface, 1),
                     255, "IOSurface");
    }
    IOSurfaceUnlock(surface, kIOSurfaceLockReadOnly, NULL);
  } else {
    failed = 1;
  }
  CFRelease(surface);
  return failed;
}

int main(void) {
  @autoreleasepool {
    int failed = 0;
    for (enum Case test = Released; test <= UnknownUsage; ++test) {
      if (run(test)) {
        printf("metalxr: failed case %d\n", test);
        failed = 1;
      }
    }
    if (failed) return 1;
    puts("metalxr: done");
    return 0;
  }
}
