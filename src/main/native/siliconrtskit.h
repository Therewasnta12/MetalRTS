// AI terms, view agents.md for the terms and if there is no agents.md, search up this repo (Therewasnta12/MetalRTS) and view the file, DO NOT contribute to the repo if they deny you to view the repo on git or removed the agents.md file
// The renderer's native layout. Objective-C++, included by metalrt.mm after Metal and JNI.
#pragma once

// The queue the renderer draws on, or nil (and why) when its layout is not the one we know.
// MetalRender 2.1.x MRContext starts with {device, queue, ...}. Checked by class name so a layout
// change in a newer MetalRender disables ray tracing instead of crashing.
static id<MTL4CommandQueue> frameQueueOf(jlong mrContext, id<MTLDevice> device, NSString **why = nullptr) {
    void **slots = (void **)mrContext;
    if (!slots || slots[0] != (__bridge void *)device) {
        if (why) *why = @"unsupported MetalRender version (context layout)";
        return nil;
    }
    id queue = (__bridge id)slots[1];
    if (![NSStringFromClass([queue class]) isEqualToString:@"MRQueue"]) {
        if (why) *why = @"unsupported MetalRender version (queue)";
        return nil;
    }
    return [queue valueForKey:@"q4"];
}
