#include "vulkan_custom_layer_common.hpp"

#include <algorithm>
#include <unordered_map>
#include <vector>

namespace mapbox::example::vulkan {

namespace {

constexpr const char* kLogTag = "VulkanTriangleLayer";

// Compiled from GLSL 450 (--target-env=vulkan1.1 -O):
//   layout(push_constant) uniform Push { mat4 u_matrix; } pc;
//   layout(location = 0) in vec2 a_position;
//   layout(location = 1) in vec4 a_color;
//   layout(location = 0) out vec4 v_color;
//   void main() {
//     gl_Position = pc.u_matrix * vec4(a_position, 0.0, 1.0);
//     v_color = a_color;
//   }
static constexpr uint32_t kTriangleVertSpv[] = {
    0x07230203u, 0x00010300u, 0x000d000bu, 0x00000027u, 0x00000000u, 0x00020011u, 0x00000001u, 0x0006000bu, 0x00000001u,
    0x4c534c47u, 0x6474732eu, 0x3035342eu, 0x00000000u, 0x0003000eu, 0x00000000u, 0x00000001u, 0x0009000fu, 0x00000000u,
    0x00000004u, 0x6e69616du, 0x00000000u, 0x0000000du, 0x00000019u, 0x00000023u, 0x00000025u, 0x00030047u, 0x0000000bu,
    0x00000002u, 0x00050048u, 0x0000000bu, 0x00000000u, 0x0000000bu, 0x00000000u, 0x00050048u, 0x0000000bu, 0x00000001u,
    0x0000000bu, 0x00000001u, 0x00050048u, 0x0000000bu, 0x00000002u, 0x0000000bu, 0x00000003u, 0x00050048u, 0x0000000bu,
    0x00000003u, 0x0000000bu, 0x00000004u, 0x00030047u, 0x00000011u, 0x00000002u, 0x00040048u, 0x00000011u, 0x00000000u,
    0x00000005u, 0x00050048u, 0x00000011u, 0x00000000u, 0x00000007u, 0x00000010u, 0x00050048u, 0x00000011u, 0x00000000u,
    0x00000023u, 0x00000000u, 0x00040047u, 0x00000019u, 0x0000001eu, 0x00000000u, 0x00040047u, 0x00000023u, 0x0000001eu,
    0x00000000u, 0x00040047u, 0x00000025u, 0x0000001eu, 0x00000001u, 0x00020013u, 0x00000002u, 0x00030021u, 0x00000003u,
    0x00000002u, 0x00030016u, 0x00000006u, 0x00000020u, 0x00040017u, 0x00000007u, 0x00000006u, 0x00000004u, 0x00040015u,
    0x00000008u, 0x00000020u, 0x00000000u, 0x0004002bu, 0x00000008u, 0x00000009u, 0x00000001u, 0x0004001cu, 0x0000000au,
    0x00000006u, 0x00000009u, 0x0006001eu, 0x0000000bu, 0x00000007u, 0x00000006u, 0x0000000au, 0x0000000au, 0x00040020u,
    0x0000000cu, 0x00000003u, 0x0000000bu, 0x0004003bu, 0x0000000cu, 0x0000000du, 0x00000003u, 0x00040015u, 0x0000000eu,
    0x00000020u, 0x00000001u, 0x0004002bu, 0x0000000eu, 0x0000000fu, 0x00000000u, 0x00040018u, 0x00000010u, 0x00000007u,
    0x00000004u, 0x0003001eu, 0x00000011u, 0x00000010u, 0x00040020u, 0x00000012u, 0x00000009u, 0x00000011u, 0x0004003bu,
    0x00000012u, 0x00000013u, 0x00000009u, 0x00040020u, 0x00000014u, 0x00000009u, 0x00000010u, 0x00040017u, 0x00000017u,
    0x00000006u, 0x00000002u, 0x00040020u, 0x00000018u, 0x00000001u, 0x00000017u, 0x0004003bu, 0x00000018u, 0x00000019u,
    0x00000001u, 0x0004002bu, 0x00000006u, 0x0000001bu, 0x00000000u, 0x0004002bu, 0x00000006u, 0x0000001cu, 0x3f800000u,
    0x00040020u, 0x00000021u, 0x00000003u, 0x00000007u, 0x0004003bu, 0x00000021u, 0x00000023u, 0x00000003u, 0x00040020u,
    0x00000024u, 0x00000001u, 0x00000007u, 0x0004003bu, 0x00000024u, 0x00000025u, 0x00000001u, 0x00050036u, 0x00000002u,
    0x00000004u, 0x00000000u, 0x00000003u, 0x000200f8u, 0x00000005u, 0x00050041u, 0x00000014u, 0x00000015u, 0x00000013u,
    0x0000000fu, 0x0004003du, 0x00000010u, 0x00000016u, 0x00000015u, 0x0004003du, 0x00000017u, 0x0000001au, 0x00000019u,
    0x00050051u, 0x00000006u, 0x0000001du, 0x0000001au, 0x00000000u, 0x00050051u, 0x00000006u, 0x0000001eu, 0x0000001au,
    0x00000001u, 0x00070050u, 0x00000007u, 0x0000001fu, 0x0000001du, 0x0000001eu, 0x0000001bu, 0x0000001cu, 0x00050091u,
    0x00000007u, 0x00000020u, 0x00000016u, 0x0000001fu, 0x00050041u, 0x00000021u, 0x00000022u, 0x0000000du, 0x0000000fu,
    0x0003003eu, 0x00000022u, 0x00000020u, 0x0004003du, 0x00000007u, 0x00000026u, 0x00000025u, 0x0003003eu, 0x00000023u,
    0x00000026u, 0x000100fdu, 0x00010038u,
};

// Compiled from GLSL 450 (--target-env=vulkan1.1 -O):
//   layout(location = 0) in vec4 v_color;
//   layout(location = 0) out vec4 outColor;
//   void main() { outColor = v_color; }
static constexpr uint32_t kPassthroughFragSpv[] = {
    0x07230203u, 0x00010300u, 0x000d000bu, 0x0000000du, 0x00000000u, 0x00020011u, 0x00000001u, 0x0006000bu, 0x00000001u,
    0x4c534c47u, 0x6474732eu, 0x3035342eu, 0x00000000u, 0x0003000eu, 0x00000000u, 0x00000001u, 0x0007000fu, 0x00000004u,
    0x00000004u, 0x6e69616du, 0x00000000u, 0x00000009u, 0x0000000bu, 0x00030010u, 0x00000004u, 0x00000007u, 0x00040047u,
    0x00000009u, 0x0000001eu, 0x00000000u, 0x00040047u, 0x0000000bu, 0x0000001eu, 0x00000000u, 0x00020013u, 0x00000002u,
    0x00030021u, 0x00000003u, 0x00000002u, 0x00030016u, 0x00000006u, 0x00000020u, 0x00040017u, 0x00000007u, 0x00000006u,
    0x00000004u, 0x00040020u, 0x00000008u, 0x00000003u, 0x00000007u, 0x0004003bu, 0x00000008u, 0x00000009u, 0x00000003u,
    0x00040020u, 0x0000000au, 0x00000001u, 0x00000007u, 0x0004003bu, 0x0000000au, 0x0000000bu, 0x00000001u, 0x00050036u,
    0x00000002u, 0x00000004u, 0x00000000u, 0x00000003u, 0x000200f8u, 0x00000005u, 0x0004003du, 0x00000007u, 0x0000000cu,
    0x0000000bu, 0x0003003eu, 0x00000009u, 0x0000000cu, 0x000100fdu, 0x00010038u,
};

struct TriangleVertex {
    float x;
    float y;
    float r;
    float g;
    float b;
    float a;
};

struct TriangleState {
    VulkanDeviceProcs procs{};
    VkDevice device = VK_NULL_HANDLE;
    VkShaderModule vertShader = VK_NULL_HANDLE;
    VkShaderModule fragShader = VK_NULL_HANDLE;
    VkPipelineLayout pipelineLayout = VK_NULL_HANDLE;
    std::vector<VulkanHostBuffer> vertexBuffers;
    std::unordered_map<uint32_t, VkPipeline> pipelines;

    ~TriangleState() {
        if (device == VK_NULL_HANDLE) {
            return;
        }
        for (auto& [key, pipeline] : pipelines) {
            procs.vkDestroyPipeline(device, pipeline, nullptr);
        }
        pipelines.clear();
        for (auto& vb : vertexBuffers) {
            vb.destroy(procs, device);
        }
        vertexBuffers.clear();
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

VkPipeline getOrCreatePipeline(TriangleState& state,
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

    VkVertexInputBindingDescription binding{};
    binding.binding = 0;
    binding.stride = sizeof(TriangleVertex);
    binding.inputRate = VK_VERTEX_INPUT_RATE_VERTEX;

    VkVertexInputAttributeDescription attrs[2]{};
    attrs[0].location = 0;
    attrs[0].binding = 0;
    attrs[0].format = VK_FORMAT_R32G32_SFLOAT;
    attrs[0].offset = offsetof(TriangleVertex, x);
    attrs[1].location = 1;
    attrs[1].binding = 0;
    attrs[1].format = VK_FORMAT_R32G32B32A32_SFLOAT;
    attrs[1].offset = offsetof(TriangleVertex, r);

    VkPipelineVertexInputStateCreateInfo vertexInput{};
    vertexInput.sType = VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO;
    vertexInput.vertexBindingDescriptionCount = 1;
    vertexInput.pVertexBindingDescriptions = &binding;
    vertexInput.vertexAttributeDescriptionCount = 2;
    vertexInput.pVertexAttributeDescriptions = attrs;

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
    depthStencil.depthTestEnable = VK_TRUE;
    depthStencil.depthWriteEnable = VK_FALSE;
    depthStencil.depthCompareOp = VK_COMPARE_OP_LESS_OR_EQUAL;

    const uint32_t attCount = colorAttachmentCount > 0 ? colorAttachmentCount : 1;
    std::vector<VkPipelineColorBlendAttachmentState> blendAttachments(attCount);
    for (uint32_t i = 0; i < attCount; ++i) {
        auto& att = blendAttachments[i];
        att.blendEnable = VK_TRUE;
        att.srcColorBlendFactor = VK_BLEND_FACTOR_ONE;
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

jlong JNICALL nativeInitialize(JNIEnv*,
                               jobject,
                               jlong instanceHandle,
                               jlong physicalDeviceHandle,
                               jlong deviceHandle,
                               jlong getInstanceProcAddrHandle,
                               jint numFramesInFlight) {
    auto instance = jlongToVkHandle<VkInstance>(instanceHandle);
    auto physicalDevice = jlongToVkHandle<VkPhysicalDevice>(physicalDeviceHandle);
    auto device = jlongToVkHandle<VkDevice>(deviceHandle);
    auto gipa = jlongToVkHandle<PFN_vkGetInstanceProcAddr>(getInstanceProcAddrHandle);

    auto* state = new TriangleState();
    if (!state->procs.load(instance, device, gipa) || !state->procs.vkGetPhysicalDeviceMemoryProperties) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "Failed to load Vulkan procs");
        delete state;
        return 0;
    }
    state->device = device;

    VkShaderModuleCreateInfo vertInfo{};
    vertInfo.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
    vertInfo.codeSize = sizeof(kTriangleVertSpv);
    vertInfo.pCode = kTriangleVertSpv;
    if (state->procs.vkCreateShaderModule(device, &vertInfo, nullptr, &state->vertShader) != VK_SUCCESS) {
        delete state;
        return 0;
    }

    VkShaderModuleCreateInfo fragInfo{};
    fragInfo.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
    fragInfo.codeSize = sizeof(kPassthroughFragSpv);
    fragInfo.pCode = kPassthroughFragSpv;
    if (state->procs.vkCreateShaderModule(device, &fragInfo, nullptr, &state->fragShader) != VK_SUCCESS) {
        delete state;
        return 0;
    }

    VkPushConstantRange pushRange{};
    pushRange.stageFlags = VK_SHADER_STAGE_VERTEX_BIT;
    pushRange.offset = 0;
    pushRange.size = 16 * sizeof(float);

    VkPipelineLayoutCreateInfo layoutInfo{};
    layoutInfo.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
    layoutInfo.pushConstantRangeCount = 1;
    layoutInfo.pPushConstantRanges = &pushRange;
    if (state->procs.vkCreatePipelineLayout(device, &layoutInfo, nullptr, &state->pipelineLayout) != VK_SUCCESS) {
        delete state;
        return 0;
    }

    VkPhysicalDeviceMemoryProperties memProps{};
    state->procs.vkGetPhysicalDeviceMemoryProperties(physicalDevice, &memProps);

    const uint32_t ringSize = static_cast<uint32_t>(std::clamp(numFramesInFlight, 1, 8));
    state->vertexBuffers.resize(ringSize);
    for (uint32_t i = 0; i < ringSize; ++i) {
        if (!state->vertexBuffers[i].create(
                state->procs, device, memProps, 3 * sizeof(TriangleVertex), VK_BUFFER_USAGE_VERTEX_BUFFER_BIT)) {
            delete state;
            return 0;
        }
    }

    return static_cast<jlong>(reinterpret_cast<uintptr_t>(state));
}

void JNICALL nativeRender(JNIEnv* env,
                          jobject,
                          jlong stateHandle,
                          jlong cmdBufHandle,
                          jlong renderPassHandle,
                          jlong framebufferHandle,
                          jint subpass,
                          jint genId,
                          jint colorAttachmentCount,
                          jint sampleCount,
                          jint frameIndex,
                          jfloat vpX,
                          jfloat vpY,
                          jfloat vpW,
                          jfloat vpH,
                          jfloat depthRangeMin,
                          jfloat depthRangeMax,
                          jint scX,
                          jint scY,
                          jint scW,
                          jint scH,
                          jfloatArray projectionMatrixArr,
                          jfloatArray positionsArr,
                          jfloatArray colorsArr) {
    if (stateHandle == 0 || !projectionMatrixArr || !positionsArr || !colorsArr) {
        return;
    }
    auto* state = reinterpret_cast<TriangleState*>(static_cast<uintptr_t>(stateHandle));
    if (state->vertexBuffers.empty()) {
        return;
    }

    float matrix[16]{};
    float positions[6]{};
    float colors[12]{};
    env->GetFloatArrayRegion(projectionMatrixArr, 0, 16, matrix);
    env->GetFloatArrayRegion(positionsArr, 0, 6, positions);
    env->GetFloatArrayRegion(colorsArr, 0, 12, colors);

    TriangleVertex verts[3]{};
    for (int i = 0; i < 3; ++i) {
        verts[i].x = positions[i * 2];
        verts[i].y = positions[i * 2 + 1];
        verts[i].r = colors[i * 4];
        verts[i].g = colors[i * 4 + 1];
        verts[i].b = colors[i * 4 + 2];
        verts[i].a = colors[i * 4 + 3];
    }

    const uint32_t slot = static_cast<uint32_t>(frameIndex) % static_cast<uint32_t>(state->vertexBuffers.size());
    state->vertexBuffers[slot].upload(verts, sizeof(verts));

    auto cmdBuf = jlongToVkHandle<VkCommandBuffer>(cmdBufHandle);
    auto renderPass = jlongToVkHandle<VkRenderPass>(renderPassHandle);
    auto framebuffer = jlongToVkHandle<VkFramebuffer>(framebufferHandle);

    VkPipeline pipeline = getOrCreatePipeline(*state,
                                              renderPass,
                                              static_cast<uint32_t>(subpass),
                                              static_cast<uint32_t>(genId),
                                              static_cast<uint32_t>(colorAttachmentCount),
                                              static_cast<uint32_t>(sampleCount));
    if (pipeline == VK_NULL_HANDLE) {
        return;
    }

    VkRect2D scissor{};
    scissor.offset = {scX, scY};
    scissor.extent = {static_cast<uint32_t>(scW), static_cast<uint32_t>(scH)};

    VkRenderPassBeginInfo rpBegin{};
    rpBegin.sType = VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO;
    rpBegin.renderPass = renderPass;
    rpBegin.framebuffer = framebuffer;
    rpBegin.renderArea = scissor;
    state->procs.vkCmdBeginRenderPass(cmdBuf, &rpBegin, VK_SUBPASS_CONTENTS_INLINE);

    state->procs.vkCmdBindPipeline(cmdBuf, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline);

    VkViewport vp{};
    vp.x = vpX;
    vp.y = vpY;
    vp.width = vpW;
    vp.height = vpH;
    vp.minDepth = depthRangeMin;
    vp.maxDepth = depthRangeMax;
    state->procs.vkCmdSetViewport(cmdBuf, 0, 1, &vp);
    state->procs.vkCmdSetScissor(cmdBuf, 0, 1, &scissor);

    state->procs.vkCmdPushConstants(
        cmdBuf, state->pipelineLayout, VK_SHADER_STAGE_VERTEX_BIT, 0, sizeof(matrix), matrix);

    VkBuffer vb = state->vertexBuffers[slot].buffer;
    VkDeviceSize offset = 0;
    state->procs.vkCmdBindVertexBuffers(cmdBuf, 0, 1, &vb, &offset);
    state->procs.vkCmdDraw(cmdBuf, 3, 1, 0, 0);

    state->procs.vkCmdEndRenderPass(cmdBuf);
}

void JNICALL nativeDeinitialize(JNIEnv*, jobject, jlong stateHandle) {
    delete reinterpret_cast<TriangleState*>(static_cast<uintptr_t>(stateHandle));
}

} // namespace

bool registerVulkanTriangleHostNatives(JNIEnv* env) {
    jclass cls = env->FindClass("com/mapbox/maps/testapp/examples/customlayer/VulkanTriangleCustomLayer");
    if (!cls) {
        return false;
    }
    const JNINativeMethod methods[] = {
        {"nativeInitialize", "(JJJJI)J", reinterpret_cast<void*>(&nativeInitialize)},
        {"nativeRender", "(JJJJIIIIIFFFFFFIIII[F[F[F)V", reinterpret_cast<void*>(&nativeRender)},
        {"nativeDeinitialize", "(J)V", reinterpret_cast<void*>(&nativeDeinitialize)},
    };
    const bool ok = env->RegisterNatives(cls, methods, sizeof(methods) / sizeof(JNINativeMethod)) >= 0;
    env->DeleteLocalRef(cls);
    return ok;
}

} // namespace mapbox::example::vulkan
