#include "vulkan_custom_layer_common.hpp"

#include <atomic>
#include <unordered_map>
#include <vector>

namespace mapbox::example::vulkan {

namespace {

constexpr const char* kLogTag = "NativeVulkanCustomLayer";

// Compiled from GLSL 450 (--target-env=vulkan1.1 -O):
//   Fullscreen triangle strip (-1,-1), (1,-1), (-1,1), (1,1) at z = 0.5.
static constexpr uint32_t kNativeQuadVertSpv[] = {
    0x07230203u, 0x00010300u, 0x000d000bu, 0x00000028u, 0x00000000u, 0x00020011u, 0x00000001u, 0x0006000bu, 0x00000001u,
    0x4c534c47u, 0x6474732eu, 0x3035342eu, 0x00000000u, 0x0003000eu, 0x00000000u, 0x00000001u, 0x0007000fu, 0x00000000u,
    0x00000004u, 0x6e69616du, 0x00000000u, 0x0000000du, 0x0000001bu, 0x00030047u, 0x0000000bu, 0x00000002u, 0x00050048u,
    0x0000000bu, 0x00000000u, 0x0000000bu, 0x00000000u, 0x00050048u, 0x0000000bu, 0x00000001u, 0x0000000bu, 0x00000001u,
    0x00050048u, 0x0000000bu, 0x00000002u, 0x0000000bu, 0x00000003u, 0x00050048u, 0x0000000bu, 0x00000003u, 0x0000000bu,
    0x00000004u, 0x00040047u, 0x0000001bu, 0x0000000bu, 0x0000002au, 0x00020013u, 0x00000002u, 0x00030021u, 0x00000003u,
    0x00000002u, 0x00030016u, 0x00000006u, 0x00000020u, 0x00040017u, 0x00000007u, 0x00000006u, 0x00000004u, 0x00040015u,
    0x00000008u, 0x00000020u, 0x00000000u, 0x0004002bu, 0x00000008u, 0x00000009u, 0x00000001u, 0x0004001cu, 0x0000000au,
    0x00000006u, 0x00000009u, 0x0006001eu, 0x0000000bu, 0x00000007u, 0x00000006u, 0x0000000au, 0x0000000au, 0x00040020u,
    0x0000000cu, 0x00000003u, 0x0000000bu, 0x0004003bu, 0x0000000cu, 0x0000000du, 0x00000003u, 0x00040015u, 0x0000000eu,
    0x00000020u, 0x00000001u, 0x0004002bu, 0x0000000eu, 0x0000000fu, 0x00000000u, 0x00040017u, 0x00000010u, 0x00000006u,
    0x00000002u, 0x0004002bu, 0x00000008u, 0x00000011u, 0x00000004u, 0x0004001cu, 0x00000012u, 0x00000010u, 0x00000011u,
    0x0004002bu, 0x00000006u, 0x00000013u, 0xbf800000u, 0x0005002cu, 0x00000010u, 0x00000014u, 0x00000013u, 0x00000013u,
    0x0004002bu, 0x00000006u, 0x00000015u, 0x3f800000u, 0x0005002cu, 0x00000010u, 0x00000016u, 0x00000015u, 0x00000013u,
    0x0005002cu, 0x00000010u, 0x00000017u, 0x00000013u, 0x00000015u, 0x0005002cu, 0x00000010u, 0x00000018u, 0x00000015u,
    0x00000015u, 0x0007002cu, 0x00000012u, 0x00000019u, 0x00000014u, 0x00000016u, 0x00000017u, 0x00000018u, 0x00040020u,
    0x0000001au, 0x00000001u, 0x0000000eu, 0x0004003bu, 0x0000001au, 0x0000001bu, 0x00000001u, 0x00040020u, 0x0000001du,
    0x00000007u, 0x00000012u, 0x00040020u, 0x0000001fu, 0x00000007u, 0x00000010u, 0x0004002bu, 0x00000006u, 0x00000022u,
    0x3f000000u, 0x00040020u, 0x00000026u, 0x00000003u, 0x00000007u, 0x00050036u, 0x00000002u, 0x00000004u, 0x00000000u,
    0x00000003u, 0x000200f8u, 0x00000005u, 0x0004003bu, 0x0000001du, 0x0000001eu, 0x00000007u, 0x0004003du, 0x0000000eu,
    0x0000001cu, 0x0000001bu, 0x0003003eu, 0x0000001eu, 0x00000019u, 0x00050041u, 0x0000001fu, 0x00000020u, 0x0000001eu,
    0x0000001cu, 0x0004003du, 0x00000010u, 0x00000021u, 0x00000020u, 0x00050051u, 0x00000006u, 0x00000023u, 0x00000021u,
    0x00000000u, 0x00050051u, 0x00000006u, 0x00000024u, 0x00000021u, 0x00000001u, 0x00070050u, 0x00000007u, 0x00000025u,
    0x00000023u, 0x00000024u, 0x00000022u, 0x00000015u, 0x00050041u, 0x00000026u, 0x00000027u, 0x0000000du, 0x0000000fu,
    0x0003003eu, 0x00000027u, 0x00000025u, 0x000100fdu, 0x00010038u,
};

// Compiled from GLSL 450 (--target-env=vulkan1.1 -O):
//   layout(push_constant) uniform Push { vec4 color; } pc;
//   layout(location = 0) out vec4 outColor;
//   void main() { outColor = pc.color; }
static constexpr uint32_t kNativeQuadFragSpv[] = {
    0x07230203u, 0x00010300u, 0x000d000bu, 0x00000012u, 0x00000000u, 0x00020011u, 0x00000001u, 0x0006000bu, 0x00000001u,
    0x4c534c47u, 0x6474732eu, 0x3035342eu, 0x00000000u, 0x0003000eu, 0x00000000u, 0x00000001u, 0x0006000fu, 0x00000004u,
    0x00000004u, 0x6e69616du, 0x00000000u, 0x00000009u, 0x00030010u, 0x00000004u, 0x00000007u, 0x00040047u, 0x00000009u,
    0x0000001eu, 0x00000000u, 0x00030047u, 0x0000000au, 0x00000002u, 0x00050048u, 0x0000000au, 0x00000000u, 0x00000023u,
    0x00000000u, 0x00020013u, 0x00000002u, 0x00030021u, 0x00000003u, 0x00000002u, 0x00030016u, 0x00000006u, 0x00000020u,
    0x00040017u, 0x00000007u, 0x00000006u, 0x00000004u, 0x00040020u, 0x00000008u, 0x00000003u, 0x00000007u, 0x0004003bu,
    0x00000008u, 0x00000009u, 0x00000003u, 0x0003001eu, 0x0000000au, 0x00000007u, 0x00040020u, 0x0000000bu, 0x00000009u,
    0x0000000au, 0x0004003bu, 0x0000000bu, 0x0000000cu, 0x00000009u, 0x00040015u, 0x0000000du, 0x00000020u, 0x00000001u,
    0x0004002bu, 0x0000000du, 0x0000000eu, 0x00000000u, 0x00040020u, 0x0000000fu, 0x00000009u, 0x00000007u, 0x00050036u,
    0x00000002u, 0x00000004u, 0x00000000u, 0x00000003u, 0x000200f8u, 0x00000005u, 0x00050041u, 0x0000000fu, 0x00000010u,
    0x0000000cu, 0x0000000eu, 0x0004003du, 0x00000007u, 0x00000011u, 0x00000010u, 0x0003003eu, 0x00000009u, 0x00000011u,
    0x000100fdu, 0x00010038u,
};

std::atomic<float> gColor[4] = {0.0f, 1.0f, 0.0f, 1.0f};

struct NativeVulkanState {
    VulkanDeviceProcs procs{};
    VkDevice device = VK_NULL_HANDLE;
    VkShaderModule vertShader = VK_NULL_HANDLE;
    VkShaderModule fragShader = VK_NULL_HANDLE;
    VkPipelineLayout pipelineLayout = VK_NULL_HANDLE;
    std::unordered_map<uint32_t, VkPipeline> pipelines;

    ~NativeVulkanState() {
        if (device == VK_NULL_HANDLE) {
            return;
        }
        for (auto& [key, pipeline] : pipelines) {
            procs.vkDestroyPipeline(device, pipeline, nullptr);
        }
        pipelines.clear();
        if (pipelineLayout != VK_NULL_HANDLE) {
            procs.vkDestroyPipelineLayout(device, pipelineLayout, nullptr);
        }
        if (vertShader != VK_NULL_HANDLE) {
            procs.vkDestroyShaderModule(device, vertShader, nullptr);
        }
        if (fragShader != VK_NULL_HANDLE) {
            procs.vkDestroyShaderModule(device, fragShader, nullptr);
        }
    }
};

// Cached JNI handles initialized once in registerVulkanNativeHostNatives.
jfieldID gNativeHandleField = nullptr;
jmethodID gInitGetInstance = nullptr;
jmethodID gInitGetDevice = nullptr;
jmethodID gInitGetGipa = nullptr;
jmethodID gRenderGetCmdBuf = nullptr;
jmethodID gRenderGetRenderPass = nullptr;
jmethodID gRenderGetFramebuffer = nullptr;
jmethodID gRenderGetSubpass = nullptr;
jmethodID gRenderGetGenId = nullptr;
jmethodID gRenderGetColorCount = nullptr;
jmethodID gRenderGetSampleCount = nullptr;
jmethodID gRenderGetVpX = nullptr;
jmethodID gRenderGetVpY = nullptr;
jmethodID gRenderGetVpW = nullptr;
jmethodID gRenderGetVpH = nullptr;
jmethodID gRenderGetVpMinD = nullptr;
jmethodID gRenderGetVpMaxD = nullptr;
jmethodID gRenderGetScX = nullptr;
jmethodID gRenderGetScY = nullptr;
jmethodID gRenderGetScW = nullptr;
jmethodID gRenderGetScH = nullptr;
jclass gConfigBuilderClass = nullptr;
jmethodID gConfigBuilderCtor = nullptr;
jmethodID gConfigBuilderBuild = nullptr;

VkPipeline getOrCreatePipeline(NativeVulkanState& state,
                               VkRenderPass renderPass,
                               uint32_t subpass,
                               uint32_t genId,
                               uint32_t colorAttachmentCount,
                               uint32_t sampleCount) {
    auto it = state.pipelines.find(genId);
    if (it != state.pipelines.end()) {
        return it->second;
    }

    VkPipelineShaderStageCreateInfo stages[2]{};
    stages[0].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    stages[0].stage = VK_SHADER_STAGE_VERTEX_BIT;
    stages[0].module = state.vertShader;
    stages[0].pName = "main";
    stages[1].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    stages[1].stage = VK_SHADER_STAGE_FRAGMENT_BIT;
    stages[1].module = state.fragShader;
    stages[1].pName = "main";

    VkPipelineVertexInputStateCreateInfo vertexInput{};
    vertexInput.sType = VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO;

    VkPipelineInputAssemblyStateCreateInfo inputAssembly{};
    inputAssembly.sType = VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO;
    inputAssembly.topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP;

    VkPipelineViewportStateCreateInfo viewportState{};
    viewportState.sType = VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO;
    viewportState.viewportCount = 1;
    viewportState.scissorCount = 1;

    VkPipelineRasterizationStateCreateInfo rasterizer{};
    rasterizer.sType = VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO;
    rasterizer.polygonMode = VK_POLYGON_MODE_FILL;
    rasterizer.cullMode = VK_CULL_MODE_NONE;
    rasterizer.frontFace = VK_FRONT_FACE_COUNTER_CLOCKWISE;
    rasterizer.lineWidth = 1.0f;

    VkPipelineMultisampleStateCreateInfo multisampling{};
    multisampling.sType = VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO;
    multisampling.rasterizationSamples = static_cast<VkSampleCountFlagBits>(sampleCount > 0 ? sampleCount : 1);

    VkPipelineDepthStencilStateCreateInfo depthStencil{};
    depthStencil.sType = VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO;
    depthStencil.depthTestEnable = VK_FALSE;
    depthStencil.depthWriteEnable = VK_FALSE;

    const uint32_t attCount = colorAttachmentCount > 0 ? colorAttachmentCount : 1;
    std::vector<VkPipelineColorBlendAttachmentState> blendAttachments(attCount);
    for (uint32_t i = 0; i < attCount; ++i) {
        auto& att = blendAttachments[i];
        att.blendEnable = VK_TRUE;
        att.srcColorBlendFactor = VK_BLEND_FACTOR_SRC_ALPHA;
        att.dstColorBlendFactor = VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
        att.colorBlendOp = VK_BLEND_OP_ADD;
        att.srcAlphaBlendFactor = VK_BLEND_FACTOR_ONE;
        att.dstAlphaBlendFactor = VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
        att.alphaBlendOp = VK_BLEND_OP_ADD;
        att.colorWriteMask = (i == 0) ? (VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT |
                                         VK_COLOR_COMPONENT_B_BIT | VK_COLOR_COMPONENT_A_BIT)
                                      : 0;
    }

    VkPipelineColorBlendStateCreateInfo colorBlending{};
    colorBlending.sType = VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO;
    colorBlending.attachmentCount = attCount;
    colorBlending.pAttachments = blendAttachments.data();

    VkDynamicState dynamicStates[] = {VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR};
    VkPipelineDynamicStateCreateInfo dynamicState{};
    dynamicState.sType = VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO;
    dynamicState.dynamicStateCount = 2;
    dynamicState.pDynamicStates = dynamicStates;

    VkGraphicsPipelineCreateInfo pipelineInfo{};
    pipelineInfo.sType = VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO;
    pipelineInfo.stageCount = 2;
    pipelineInfo.pStages = stages;
    pipelineInfo.pVertexInputState = &vertexInput;
    pipelineInfo.pInputAssemblyState = &inputAssembly;
    pipelineInfo.pViewportState = &viewportState;
    pipelineInfo.pRasterizationState = &rasterizer;
    pipelineInfo.pMultisampleState = &multisampling;
    pipelineInfo.pDepthStencilState = &depthStencil;
    pipelineInfo.pColorBlendState = &colorBlending;
    pipelineInfo.pDynamicState = &dynamicState;
    pipelineInfo.layout = state.pipelineLayout;
    pipelineInfo.renderPass = renderPass;
    pipelineInfo.subpass = subpass;

    VkPipeline pipeline = VK_NULL_HANDLE;
    if (state.procs.vkCreateGraphicsPipelines(state.device, VK_NULL_HANDLE, 1, &pipelineInfo, nullptr, &pipeline) !=
        VK_SUCCESS) {
        return VK_NULL_HANDLE;
    }
    state.pipelines.emplace(genId, pipeline);
    return pipeline;
}

void recordQuad(JNIEnv* env, NativeVulkanState& state, jobject renderCtx, bool beginEndPass) {
    if (state.device == VK_NULL_HANDLE) {
        return;
    }
    auto cmdBuf = jlongToVkHandle<VkCommandBuffer>(env->CallLongMethod(renderCtx, gRenderGetCmdBuf));
    auto renderPass = jlongToVkHandle<VkRenderPass>(env->CallLongMethod(renderCtx, gRenderGetRenderPass));
    auto framebuffer = jlongToVkHandle<VkFramebuffer>(env->CallLongMethod(renderCtx, gRenderGetFramebuffer));
    auto subpass = static_cast<uint32_t>(env->CallIntMethod(renderCtx, gRenderGetSubpass));
    auto genId = static_cast<uint32_t>(env->CallIntMethod(renderCtx, gRenderGetGenId));
    auto colorCount = static_cast<uint32_t>(env->CallIntMethod(renderCtx, gRenderGetColorCount));
    auto sampleCount = static_cast<uint32_t>(env->CallIntMethod(renderCtx, gRenderGetSampleCount));

    VkViewport vp{};
    vp.x = env->CallFloatMethod(renderCtx, gRenderGetVpX);
    vp.y = env->CallFloatMethod(renderCtx, gRenderGetVpY);
    vp.width = env->CallFloatMethod(renderCtx, gRenderGetVpW);
    vp.height = env->CallFloatMethod(renderCtx, gRenderGetVpH);
    vp.minDepth = env->CallFloatMethod(renderCtx, gRenderGetVpMinD);
    vp.maxDepth = env->CallFloatMethod(renderCtx, gRenderGetVpMaxD);

    VkRect2D scissor{};
    scissor.offset = {env->CallIntMethod(renderCtx, gRenderGetScX), env->CallIntMethod(renderCtx, gRenderGetScY)};
    scissor.extent = {static_cast<uint32_t>(env->CallIntMethod(renderCtx, gRenderGetScW)),
                      static_cast<uint32_t>(env->CallIntMethod(renderCtx, gRenderGetScH))};

    VkPipeline pipeline = getOrCreatePipeline(state, renderPass, subpass, genId, colorCount, sampleCount);
    if (pipeline == VK_NULL_HANDLE) {
        return;
    }

    if (beginEndPass) {
        VkRenderPassBeginInfo rpBegin{};
        rpBegin.sType = VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO;
        rpBegin.renderPass = renderPass;
        rpBegin.framebuffer = framebuffer;
        rpBegin.renderArea = scissor;
        state.procs.vkCmdBeginRenderPass(cmdBuf, &rpBegin, VK_SUBPASS_CONTENTS_INLINE);
    }

    const float color[4] = {gColor[0].load(std::memory_order_relaxed),
                            gColor[1].load(std::memory_order_relaxed),
                            gColor[2].load(std::memory_order_relaxed),
                            gColor[3].load(std::memory_order_relaxed)};
    state.procs.vkCmdBindPipeline(cmdBuf, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline);
    state.procs.vkCmdSetViewport(cmdBuf, 0, 1, &vp);
    state.procs.vkCmdSetScissor(cmdBuf, 0, 1, &scissor);
    state.procs.vkCmdPushConstants(cmdBuf, state.pipelineLayout, VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(color), color);
    state.procs.vkCmdDraw(cmdBuf, 4, 1, 0, 0);

    if (beginEndPass) {
        state.procs.vkCmdEndRenderPass(cmdBuf);
    }
}

void JNICALL nativeInitialize(JNIEnv* env, jobject thiz, jobject initCtx) {
    if (auto oldHandle = env->GetLongField(thiz, gNativeHandleField); oldHandle != 0) {
        delete reinterpret_cast<NativeVulkanState*>(static_cast<uintptr_t>(oldHandle));
        env->SetLongField(thiz, gNativeHandleField, 0);
    }

    auto instance = jlongToVkHandle<VkInstance>(env->CallLongMethod(initCtx, gInitGetInstance));
    auto device = jlongToVkHandle<VkDevice>(env->CallLongMethod(initCtx, gInitGetDevice));
    auto gipa = jlongToVkHandle<PFN_vkGetInstanceProcAddr>(env->CallLongMethod(initCtx, gInitGetGipa));

    auto* state = new NativeVulkanState();
    if (!state->procs.load(instance, device, gipa)) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "Failed to load Vulkan device procs");
        delete state;
        return;
    }
    state->device = device;

    VkShaderModuleCreateInfo vertInfo{};
    vertInfo.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
    vertInfo.codeSize = sizeof(kNativeQuadVertSpv);
    vertInfo.pCode = kNativeQuadVertSpv;
    if (state->procs.vkCreateShaderModule(device, &vertInfo, nullptr, &state->vertShader) != VK_SUCCESS) {
        delete state;
        return;
    }

    VkShaderModuleCreateInfo fragInfo{};
    fragInfo.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
    fragInfo.codeSize = sizeof(kNativeQuadFragSpv);
    fragInfo.pCode = kNativeQuadFragSpv;
    if (state->procs.vkCreateShaderModule(device, &fragInfo, nullptr, &state->fragShader) != VK_SUCCESS) {
        delete state;
        return;
    }

    VkPushConstantRange pushRange{};
    pushRange.stageFlags = VK_SHADER_STAGE_FRAGMENT_BIT;
    pushRange.offset = 0;
    pushRange.size = 4 * sizeof(float);

    VkPipelineLayoutCreateInfo layoutInfo{};
    layoutInfo.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
    layoutInfo.pushConstantRangeCount = 1;
    layoutInfo.pPushConstantRanges = &pushRange;
    if (state->procs.vkCreatePipelineLayout(device, &layoutInfo, nullptr, &state->pipelineLayout) != VK_SUCCESS) {
        delete state;
        return;
    }

    env->SetLongField(thiz, gNativeHandleField, static_cast<jlong>(reinterpret_cast<uintptr_t>(state)));
}

jobject JNICALL nativePrerender(JNIEnv* env, jobject, jobject, jobject) {
    jobject builder = env->NewObject(gConfigBuilderClass, gConfigBuilderCtor);
    jobject config = env->CallObjectMethod(builder, gConfigBuilderBuild);
    env->DeleteLocalRef(builder);
    return config;
}

void JNICALL nativeRender(JNIEnv* env, jobject thiz, jobject, jobject renderCtx) {
    auto handle = env->GetLongField(thiz, gNativeHandleField);
    if (handle == 0) {
        return;
    }
    recordQuad(env, *reinterpret_cast<NativeVulkanState*>(static_cast<uintptr_t>(handle)), renderCtx, true);
}

void JNICALL nativeRenderToTile(JNIEnv* env, jobject thiz, jobject, jobject renderCtx) {
    auto handle = env->GetLongField(thiz, gNativeHandleField);
    if (handle == 0) {
        return;
    }
    recordQuad(env, *reinterpret_cast<NativeVulkanState*>(static_cast<uintptr_t>(handle)), renderCtx, false);
}

void JNICALL nativeDeinitialize(JNIEnv* env, jobject thiz) {
    if (auto handle = env->GetLongField(thiz, gNativeHandleField); handle != 0) {
        delete reinterpret_cast<NativeVulkanState*>(static_cast<uintptr_t>(handle));
        env->SetLongField(thiz, gNativeHandleField, 0);
    }
}

void JNICALL nativeSetColor(JNIEnv*, jobject, jfloat red, jfloat green, jfloat blue, jfloat alpha) {
    gColor[0].store(red, std::memory_order_relaxed);
    gColor[1].store(green, std::memory_order_relaxed);
    gColor[2].store(blue, std::memory_order_relaxed);
    gColor[3].store(alpha, std::memory_order_relaxed);
}

} // namespace

bool registerVulkanNativeHostNatives(JNIEnv* env) {
    jclass hostCls = env->FindClass("com/mapbox/maps/testapp/examples/customlayer/NativeVulkanExampleCustomLayer");
    if (!hostCls) {
        return false;
    }
    gNativeHandleField = env->GetFieldID(hostCls, "nativeHandle", "J");

    jclass initCls = env->FindClass("com/mapbox/maps/CustomLayerVulkanInitContext");
    gInitGetInstance = env->GetMethodID(initCls, "getInstance", "()J");
    gInitGetDevice = env->GetMethodID(initCls, "getDevice", "()J");
    gInitGetGipa = env->GetMethodID(initCls, "getGetInstanceProcAddr", "()J");
    env->DeleteLocalRef(initCls);

    jclass renderCls = env->FindClass("com/mapbox/maps/CustomLayerVulkanRenderContext");
    gRenderGetCmdBuf = env->GetMethodID(renderCls, "getCommandBuffer", "()J");
    gRenderGetRenderPass = env->GetMethodID(renderCls, "getRenderPass", "()J");
    gRenderGetFramebuffer = env->GetMethodID(renderCls, "getFramebuffer", "()J");
    gRenderGetSubpass = env->GetMethodID(renderCls, "getSubpass", "()I");
    gRenderGetGenId = env->GetMethodID(renderCls, "getRenderPassGenerationId", "()I");
    gRenderGetColorCount = env->GetMethodID(renderCls, "getColorAttachmentCount", "()I");
    gRenderGetSampleCount = env->GetMethodID(renderCls, "getSampleCount", "()I");
    gRenderGetVpX = env->GetMethodID(renderCls, "getViewportX", "()F");
    gRenderGetVpY = env->GetMethodID(renderCls, "getViewportY", "()F");
    gRenderGetVpW = env->GetMethodID(renderCls, "getViewportWidth", "()F");
    gRenderGetVpH = env->GetMethodID(renderCls, "getViewportHeight", "()F");
    gRenderGetVpMinD = env->GetMethodID(renderCls, "getViewportMinDepth", "()F");
    gRenderGetVpMaxD = env->GetMethodID(renderCls, "getViewportMaxDepth", "()F");
    gRenderGetScX = env->GetMethodID(renderCls, "getScissorX", "()I");
    gRenderGetScY = env->GetMethodID(renderCls, "getScissorY", "()I");
    gRenderGetScW = env->GetMethodID(renderCls, "getScissorWidth", "()I");
    gRenderGetScH = env->GetMethodID(renderCls, "getScissorHeight", "()I");
    env->DeleteLocalRef(renderCls);

    jclass localBuilderCls = env->FindClass("com/mapbox/maps/CustomLayerRenderConfiguration$Builder");
    gConfigBuilderClass = static_cast<jclass>(env->NewGlobalRef(localBuilderCls));
    env->DeleteLocalRef(localBuilderCls);
    gConfigBuilderCtor = env->GetMethodID(gConfigBuilderClass, "<init>", "()V");
    gConfigBuilderBuild =
        env->GetMethodID(gConfigBuilderClass, "build", "()Lcom/mapbox/maps/CustomLayerRenderConfiguration;");

    const JNINativeMethod methods[] = {
        {"initialize", "(Lcom/mapbox/maps/CustomLayerVulkanInitContext;)V", reinterpret_cast<void*>(&nativeInitialize)},
        {"prerender",
         "(Lcom/mapbox/maps/CustomLayerRenderParameters;Lcom/mapbox/maps/CustomLayerVulkanPrerenderContext;)Lcom/"
         "mapbox/maps/CustomLayerRenderConfiguration;",
         reinterpret_cast<void*>(&nativePrerender)},
        {"render",
         "(Lcom/mapbox/maps/CustomLayerRenderParameters;Lcom/mapbox/maps/CustomLayerVulkanRenderContext;)V",
         reinterpret_cast<void*>(&nativeRender)},
        {"renderToTile",
         "(Lcom/mapbox/maps/CanonicalTileID;Lcom/mapbox/maps/CustomLayerVulkanRenderContext;)V",
         reinterpret_cast<void*>(&nativeRenderToTile)},
        {"deinitialize", "()V", reinterpret_cast<void*>(&nativeDeinitialize)},
        {"setColor", "(FFFF)V", reinterpret_cast<void*>(&nativeSetColor)},
    };

    const bool ok = env->RegisterNatives(hostCls, methods, sizeof(methods) / sizeof(JNINativeMethod)) >= 0;
    env->DeleteLocalRef(hostCls);
    return ok;
}

} // namespace mapbox::example::vulkan
