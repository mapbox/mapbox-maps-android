#include "vulkan_custom_layer_common.hpp"

#include <memory>
#include <unordered_map>
#include <vector>

namespace {

constexpr const char* kLogTag = "VulkanCustomLayerExample";

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, kLogTag, __VA_ARGS__)

using mapbox::example::vulkan::jlongToVkHandle;
using mapbox::example::vulkan::VulkanDeviceProcs;

// Compiled from GLSL 450 (--target-env=vulkan1.1 -O):
//   Fullscreen triangle strip (-1,-1), (1,-1), (-1,1), (1,1) at z = 0.5.
constexpr uint32_t kVertSpv[] = {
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

// Compiled from GLSL 450 (--target-env=vulkan1.1):
//   layout(push_constant) uniform PushConstants { vec4 color; } pc;
//   layout(location = 0) out vec4 o_color;
//   void main() { o_color = pc.color; }
constexpr uint32_t kFragSpv[] = {
    0x07230203u, 0x00010300u, 0x000d000bu, 0x00000012u, 0x00000000u, 0x00020011u, 0x00000001u, 0x0006000bu, 0x00000001u,
    0x4c534c47u, 0x6474732eu, 0x3035342eu, 0x00000000u, 0x0003000eu, 0x00000000u, 0x00000001u, 0x0006000fu, 0x00000004u,
    0x00000004u, 0x6e69616du, 0x00000000u, 0x00000009u, 0x00030010u, 0x00000004u, 0x00000007u, 0x00030003u, 0x00000002u,
    0x000001c2u, 0x000a0004u, 0x475f4c47u, 0x4c474f4fu, 0x70635f45u, 0x74735f70u, 0x5f656c79u, 0x656e696cu, 0x7269645fu,
    0x69746365u, 0x00006576u, 0x00080004u, 0x475f4c47u, 0x4c474f4fu, 0x6e695f45u, 0x64756c63u, 0x69645f65u, 0x74636572u,
    0x00657669u, 0x00040005u, 0x00000004u, 0x6e69616du, 0x00000000u, 0x00040005u, 0x00000009u, 0x6f635f6fu, 0x00726f6cu,
    0x00060005u, 0x0000000au, 0x68737550u, 0x736e6f43u, 0x746e6174u, 0x00000073u, 0x00050006u, 0x0000000au, 0x00000000u,
    0x6f6c6f63u, 0x00000072u, 0x00030005u, 0x0000000cu, 0x00006370u, 0x00040047u, 0x00000009u, 0x0000001eu, 0x00000000u,
    0x00030047u, 0x0000000au, 0x00000002u, 0x00050048u, 0x0000000au, 0x00000000u, 0x00000023u, 0x00000000u, 0x00020013u,
    0x00000002u, 0x00030021u, 0x00000003u, 0x00000002u, 0x00030016u, 0x00000006u, 0x00000020u, 0x00040017u, 0x00000007u,
    0x00000006u, 0x00000004u, 0x00040020u, 0x00000008u, 0x00000003u, 0x00000007u, 0x0004003bu, 0x00000008u, 0x00000009u,
    0x00000003u, 0x0003001eu, 0x0000000au, 0x00000007u, 0x00040020u, 0x0000000bu, 0x00000009u, 0x0000000au, 0x0004003bu,
    0x0000000bu, 0x0000000cu, 0x00000009u, 0x00040015u, 0x0000000du, 0x00000020u, 0x00000001u, 0x0004002bu, 0x0000000du,
    0x0000000eu, 0x00000000u, 0x00040020u, 0x0000000fu, 0x00000009u, 0x00000007u, 0x00050036u, 0x00000002u, 0x00000004u,
    0x00000000u, 0x00000003u, 0x000200f8u, 0x00000005u, 0x00050041u, 0x0000000fu, 0x00000010u, 0x0000000cu, 0x0000000eu,
    0x0004003du, 0x00000007u, 0x00000011u, 0x00000010u, 0x0003003eu, 0x00000009u, 0x00000011u, 0x000100fdu, 0x00010038u,
};

struct VulkanState {
    VulkanDeviceProcs procs{};
    VkDevice device = VK_NULL_HANDLE;
    VkShaderModule vertShader = VK_NULL_HANDLE;
    VkShaderModule fragShader = VK_NULL_HANDLE;
    VkPipelineLayout pipelineLayout = VK_NULL_HANDLE;
    std::unordered_map<uint32_t, VkPipeline> pipelines;

    ~VulkanState() { reset(); }

    void reset() {
        if (device != VK_NULL_HANDLE) {
            for (const auto& [_, pipeline] : pipelines) {
                if (procs.vkDestroyPipeline && pipeline != VK_NULL_HANDLE) {
                    procs.vkDestroyPipeline(device, pipeline, nullptr);
                }
            }
            pipelines.clear();
            if (procs.vkDestroyPipelineLayout && pipelineLayout != VK_NULL_HANDLE) {
                procs.vkDestroyPipelineLayout(device, pipelineLayout, nullptr);
            }
            if (procs.vkDestroyShaderModule && vertShader != VK_NULL_HANDLE) {
                procs.vkDestroyShaderModule(device, vertShader, nullptr);
            }
            if (procs.vkDestroyShaderModule && fragShader != VK_NULL_HANDLE) {
                procs.vkDestroyShaderModule(device, fragShader, nullptr);
            }
        }
        device = VK_NULL_HANDLE;
        vertShader = VK_NULL_HANDLE;
        fragShader = VK_NULL_HANDLE;
        pipelineLayout = VK_NULL_HANDLE;
        pipelines.clear();
    }

    VkPipeline getOrCreatePipeline(VkRenderPass renderPass,
                                   uint32_t subpass,
                                   uint32_t generationId,
                                   uint32_t colorAttachmentCount,
                                   uint32_t sampleCount) {
        auto it = pipelines.find(generationId);
        if (it != pipelines.end()) {
            return it->second;
        }

        VkPipelineShaderStageCreateInfo stages[2]{};
        stages[0].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
        stages[0].stage = VK_SHADER_STAGE_VERTEX_BIT;
        stages[0].module = vertShader;
        stages[0].pName = "main";

        stages[1].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
        stages[1].stage = VK_SHADER_STAGE_FRAGMENT_BIT;
        stages[1].module = fragShader;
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
        multisampling.rasterizationSamples = static_cast<VkSampleCountFlagBits>(sampleCount);

        VkPipelineDepthStencilStateCreateInfo depthStencil{};
        depthStencil.sType = VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO;
        depthStencil.depthTestEnable = VK_FALSE;
        depthStencil.depthWriteEnable = VK_FALSE;

        std::vector<VkPipelineColorBlendAttachmentState> blendAttachments(colorAttachmentCount);
        for (uint32_t i = 0; i < colorAttachmentCount; ++i) {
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
        colorBlending.attachmentCount = static_cast<uint32_t>(blendAttachments.size());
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
        pipelineInfo.layout = pipelineLayout;
        pipelineInfo.renderPass = renderPass;
        pipelineInfo.subpass = subpass;

        VkPipeline pipeline = VK_NULL_HANDLE;
        const VkResult res =
            procs.vkCreateGraphicsPipelines(device, VK_NULL_HANDLE, 1, &pipelineInfo, nullptr, &pipeline);
        if (res != VK_SUCCESS) {
            LOGE("vkCreateGraphicsPipelines failed: %d", res);
            return VK_NULL_HANDLE;
        }

        pipelines.emplace(generationId, pipeline);
        return pipeline;
    }

    void recordQuad(VkCommandBuffer cmdBuf,
                    VkRenderPass renderPass,
                    uint32_t subpass,
                    uint32_t generationId,
                    uint32_t colorAttachmentCount,
                    uint32_t sampleCount,
                    float vpX,
                    float vpY,
                    float vpW,
                    float vpH,
                    float vpMinDepth,
                    float vpMaxDepth,
                    int32_t scX,
                    int32_t scY,
                    uint32_t scW,
                    uint32_t scH,
                    const float color[4]) {
        VkPipeline pipeline = getOrCreatePipeline(renderPass, subpass, generationId, colorAttachmentCount, sampleCount);
        if (pipeline == VK_NULL_HANDLE) {
            return;
        }

        procs.vkCmdBindPipeline(cmdBuf, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline);

        VkViewport vp{};
        vp.x = vpX;
        vp.y = vpY;
        vp.width = vpW;
        vp.height = vpH;
        vp.minDepth = vpMinDepth;
        vp.maxDepth = vpMaxDepth;
        procs.vkCmdSetViewport(cmdBuf, 0, 1, &vp);

        VkRect2D scissor{};
        scissor.offset = {scX, scY};
        scissor.extent = {scW, scH};
        procs.vkCmdSetScissor(cmdBuf, 0, 1, &scissor);

        procs.vkCmdPushConstants(cmdBuf, pipelineLayout, VK_SHADER_STAGE_FRAGMENT_BIT, 0, sizeof(float) * 4, color);
        procs.vkCmdDraw(cmdBuf, 4, 1, 0, 0);
    }
};

VulkanState* jlongToState(jlong handle) { return reinterpret_cast<VulkanState*>(static_cast<uintptr_t>(handle)); }

jlong JNICALL nativeInitializeVulkan(JNIEnv*, jobject, jlong instanceHandle, jlong deviceHandle, jlong procAddrHandle) {
    auto instance = jlongToVkHandle<VkInstance>(instanceHandle);
    auto device = jlongToVkHandle<VkDevice>(deviceHandle);
    auto getInstanceProcAddr = jlongToVkHandle<PFN_vkGetInstanceProcAddr>(procAddrHandle);

    auto state = std::make_unique<VulkanState>();
    if (!state->procs.load(instance, device, getInstanceProcAddr)) {
        LOGE("Failed to load Vulkan device procs");
        return 0;
    }

    state->device = device;

    VkShaderModuleCreateInfo vertInfo{};
    vertInfo.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
    vertInfo.codeSize = sizeof(kVertSpv);
    vertInfo.pCode = kVertSpv;
    if (state->procs.vkCreateShaderModule(device, &vertInfo, nullptr, &state->vertShader) != VK_SUCCESS) {
        LOGE("Failed to create vertex shader module");
        return 0;
    }

    VkShaderModuleCreateInfo fragInfo{};
    fragInfo.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
    fragInfo.codeSize = sizeof(kFragSpv);
    fragInfo.pCode = kFragSpv;
    if (state->procs.vkCreateShaderModule(device, &fragInfo, nullptr, &state->fragShader) != VK_SUCCESS) {
        LOGE("Failed to create fragment shader module");
        return 0;
    }

    VkPushConstantRange pushConstantRange{};
    pushConstantRange.stageFlags = VK_SHADER_STAGE_FRAGMENT_BIT;
    pushConstantRange.offset = 0;
    pushConstantRange.size = sizeof(float) * 4;

    VkPipelineLayoutCreateInfo layoutInfo{};
    layoutInfo.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
    layoutInfo.pushConstantRangeCount = 1;
    layoutInfo.pPushConstantRanges = &pushConstantRange;
    if (state->procs.vkCreatePipelineLayout(device, &layoutInfo, nullptr, &state->pipelineLayout) != VK_SUCCESS) {
        LOGE("Failed to create pipeline layout");
        return 0;
    }

    return static_cast<jlong>(reinterpret_cast<uintptr_t>(state.release()));
}

void JNICALL nativeRenderVulkan(JNIEnv*,
                                jobject,
                                jlong stateHandle,
                                jlong cmdBufHandle,
                                jlong renderPassHandle,
                                jlong framebufferHandle,
                                jint subpass,
                                jint generationId,
                                jint colorAttachmentCount,
                                jint sampleCount,
                                jfloat vpX,
                                jfloat vpY,
                                jfloat vpW,
                                jfloat vpH,
                                jfloat vpMinDepth,
                                jfloat vpMaxDepth,
                                jint scX,
                                jint scY,
                                jint scW,
                                jint scH,
                                jfloat r,
                                jfloat g,
                                jfloat b,
                                jfloat a) {
    auto* state = jlongToState(stateHandle);
    if (!state || state->device == VK_NULL_HANDLE) {
        return;
    }

    auto cmdBuf = jlongToVkHandle<VkCommandBuffer>(cmdBufHandle);
    auto renderPass = jlongToVkHandle<VkRenderPass>(renderPassHandle);
    auto framebuffer = jlongToVkHandle<VkFramebuffer>(framebufferHandle);

    VkRenderPassBeginInfo rpBegin{};
    rpBegin.sType = VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO;
    rpBegin.renderPass = renderPass;
    rpBegin.framebuffer = framebuffer;
    rpBegin.renderArea.offset = {scX, scY};
    rpBegin.renderArea.extent = {static_cast<uint32_t>(scW), static_cast<uint32_t>(scH)};

    const float color[4] = {r, g, b, a};
    state->procs.vkCmdBeginRenderPass(cmdBuf, &rpBegin, VK_SUBPASS_CONTENTS_INLINE);
    state->recordQuad(cmdBuf,
                      renderPass,
                      static_cast<uint32_t>(subpass),
                      static_cast<uint32_t>(generationId),
                      static_cast<uint32_t>(colorAttachmentCount),
                      static_cast<uint32_t>(sampleCount),
                      vpX,
                      vpY,
                      vpW,
                      vpH,
                      vpMinDepth,
                      vpMaxDepth,
                      scX,
                      scY,
                      static_cast<uint32_t>(scW),
                      static_cast<uint32_t>(scH),
                      color);
    state->procs.vkCmdEndRenderPass(cmdBuf);
}

void JNICALL nativeRenderToTileVulkan(JNIEnv*,
                                      jobject,
                                      jlong stateHandle,
                                      jlong cmdBufHandle,
                                      jlong renderPassHandle,
                                      jint subpass,
                                      jint generationId,
                                      jint colorAttachmentCount,
                                      jint sampleCount,
                                      jfloat vpX,
                                      jfloat vpY,
                                      jfloat vpW,
                                      jfloat vpH,
                                      jfloat vpMinDepth,
                                      jfloat vpMaxDepth,
                                      jint scX,
                                      jint scY,
                                      jint scW,
                                      jint scH,
                                      jfloat r,
                                      jfloat g,
                                      jfloat b,
                                      jfloat a) {
    auto* state = jlongToState(stateHandle);
    if (!state || state->device == VK_NULL_HANDLE) {
        return;
    }

    const float color[4] = {r, g, b, a};
    auto cmdBuf = jlongToVkHandle<VkCommandBuffer>(cmdBufHandle);
    auto renderPass = jlongToVkHandle<VkRenderPass>(renderPassHandle);
    state->recordQuad(cmdBuf,
                      renderPass,
                      static_cast<uint32_t>(subpass),
                      static_cast<uint32_t>(generationId),
                      static_cast<uint32_t>(colorAttachmentCount),
                      static_cast<uint32_t>(sampleCount),
                      vpX,
                      vpY,
                      vpW,
                      vpH,
                      vpMinDepth,
                      vpMaxDepth,
                      scX,
                      scY,
                      static_cast<uint32_t>(scW),
                      static_cast<uint32_t>(scH),
                      color);
}

void JNICALL nativeDeinitializeVulkan(JNIEnv*, jobject, jlong stateHandle) { delete jlongToState(stateHandle); }

} // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        return JNI_ERR;
    }

    jclass cls = env->FindClass("com/mapbox/maps/testapp/examples/customlayer/VulkanExampleCustomLayer");
    if (!cls) {
        return JNI_ERR;
    }

    const JNINativeMethod methods[] = {
        {"nativeInitializeVulkan", "(JJJ)J", reinterpret_cast<void*>(&nativeInitializeVulkan)},
        {"nativeRenderVulkan", "(JJJJIIIIFFFFFFIIIIFFFF)V", reinterpret_cast<void*>(&nativeRenderVulkan)},
        {"nativeRenderToTileVulkan", "(JJJIIIIFFFFFFIIIIFFFF)V", reinterpret_cast<void*>(&nativeRenderToTileVulkan)},
        {"nativeDeinitializeVulkan", "(J)V", reinterpret_cast<void*>(&nativeDeinitializeVulkan)},
    };

    if (env->RegisterNatives(cls, methods, sizeof(methods) / sizeof(JNINativeMethod)) < 0) {
        env->ExceptionDescribe();
        env->DeleteLocalRef(cls);
        return JNI_ERR;
    }
    env->DeleteLocalRef(cls);

    if (!mapbox::example::vulkan::registerVulkanNativeHostNatives(env) ||
        !mapbox::example::vulkan::registerVulkanTriangleHostNatives(env) ||
        !mapbox::example::vulkan::registerVulkanGlobeHostNatives(env)) {
        env->ExceptionDescribe();
        return JNI_ERR;
    }

    return JNI_VERSION_1_6;
}
