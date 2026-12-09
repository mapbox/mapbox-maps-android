#include "vulkan_custom_layer_common.hpp"

#include <algorithm>
#include <unordered_map>
#include <vector>

namespace mapbox::example::vulkan {

namespace {

constexpr const char* kLogTag = "VulkanGlobeLayer";

// Compiled from GLSL 450 (--target-env=vulkan1.1 -O):
//   layout(push_constant) uniform Push { mat4 u_matrix; } pc;
//   layout(location = 0) in vec3 a_pos;
//   layout(location = 1) in vec4 a_color;
//   layout(location = 0) out vec4 v_color;
//   void main() {
//     gl_Position = pc.u_matrix * vec4(a_pos, 1.0);
//     v_color = vec4(a_color.rgb, 0.85);
//   }
static constexpr uint32_t kGlobeSimpleVertSpv[] = {
    0x07230203u, 0x00010300u, 0x000d000bu, 0x0000002du, 0x00000000u, 0x00020011u, 0x00000001u, 0x0006000bu, 0x00000001u,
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
    0x00000006u, 0x00000003u, 0x00040020u, 0x00000018u, 0x00000001u, 0x00000017u, 0x0004003bu, 0x00000018u, 0x00000019u,
    0x00000001u, 0x0004002bu, 0x00000006u, 0x0000001bu, 0x3f800000u, 0x00040020u, 0x00000021u, 0x00000003u, 0x00000007u,
    0x0004003bu, 0x00000021u, 0x00000023u, 0x00000003u, 0x00040020u, 0x00000024u, 0x00000001u, 0x00000007u, 0x0004003bu,
    0x00000024u, 0x00000025u, 0x00000001u, 0x0004002bu, 0x00000006u, 0x00000028u, 0x3f59999au, 0x00050036u, 0x00000002u,
    0x00000004u, 0x00000000u, 0x00000003u, 0x000200f8u, 0x00000005u, 0x00050041u, 0x00000014u, 0x00000015u, 0x00000013u,
    0x0000000fu, 0x0004003du, 0x00000010u, 0x00000016u, 0x00000015u, 0x0004003du, 0x00000017u, 0x0000001au, 0x00000019u,
    0x00050051u, 0x00000006u, 0x0000001cu, 0x0000001au, 0x00000000u, 0x00050051u, 0x00000006u, 0x0000001du, 0x0000001au,
    0x00000001u, 0x00050051u, 0x00000006u, 0x0000001eu, 0x0000001au, 0x00000002u, 0x00070050u, 0x00000007u, 0x0000001fu,
    0x0000001cu, 0x0000001du, 0x0000001eu, 0x0000001bu, 0x00050091u, 0x00000007u, 0x00000020u, 0x00000016u, 0x0000001fu,
    0x00050041u, 0x00000021u, 0x00000022u, 0x0000000du, 0x0000000fu, 0x0003003eu, 0x00000022u, 0x00000020u, 0x0004003du,
    0x00000007u, 0x00000026u, 0x00000025u, 0x00050051u, 0x00000006u, 0x00000029u, 0x00000026u, 0x00000000u, 0x00050051u,
    0x00000006u, 0x0000002au, 0x00000026u, 0x00000001u, 0x00050051u, 0x00000006u, 0x0000002bu, 0x00000026u, 0x00000002u,
    0x00070050u, 0x00000007u, 0x0000002cu, 0x00000029u, 0x0000002au, 0x0000002bu, 0x00000028u, 0x0003003eu, 0x00000023u,
    0x0000002cu, 0x000100fdu, 0x00010038u,
};

// Compiled from GLSL 450 (--target-env=vulkan1.1 -O):
//   layout(set = 0, binding = 0) uniform GlobeUBO {
//     mat4 u_matrix_merc; mat4 u_matrix_ecef; float u_transition;
//   } ubo;
//   layout(location = 0) in vec3 a_pos_merc;
//   layout(location = 1) in vec3 a_pos_ecef;
//   layout(location = 2) in vec4 a_color;
//   layout(location = 0) out vec4 v_color;
//   void main() {
//     vec4 pos_merc = ubo.u_matrix_merc * vec4(a_pos_merc, 1.0);
//     vec4 pos_ecef = ubo.u_matrix_ecef * vec4(a_pos_ecef, 1.0);
//     gl_Position = mix(pos_merc, pos_ecef, clamp(ubo.u_transition, 0.0, 1.0));
//     gl_PointSize = 32.0;
//     v_color = vec4(a_color.rgb, 0.85);
//   }
static constexpr uint32_t kGlobeTransitionVertSpv[] = {
    0x07230203u, 0x00010300u, 0x000d000bu, 0x00000047u, 0x00000000u, 0x00020011u, 0x00000001u, 0x0006000bu, 0x00000001u,
    0x4c534c47u, 0x6474732eu, 0x3035342eu, 0x00000000u, 0x0003000eu, 0x00000000u, 0x00000001u, 0x000a000fu, 0x00000000u,
    0x00000004u, 0x6e69616du, 0x00000000u, 0x00000015u, 0x00000021u, 0x0000002du, 0x0000003du, 0x0000003fu, 0x00030047u,
    0x0000000bu, 0x00000002u, 0x00040048u, 0x0000000bu, 0x00000000u, 0x00000005u, 0x00050048u, 0x0000000bu, 0x00000000u,
    0x00000007u, 0x00000010u, 0x00050048u, 0x0000000bu, 0x00000000u, 0x00000023u, 0x00000000u, 0x00040048u, 0x0000000bu,
    0x00000001u, 0x00000005u, 0x00050048u, 0x0000000bu, 0x00000001u, 0x00000007u, 0x00000010u, 0x00050048u, 0x0000000bu,
    0x00000001u, 0x00000023u, 0x00000040u, 0x00050048u, 0x0000000bu, 0x00000002u, 0x00000023u, 0x00000080u, 0x00040047u,
    0x0000000du, 0x00000021u, 0x00000000u, 0x00040047u, 0x0000000du, 0x00000022u, 0x00000000u, 0x00040047u, 0x00000015u,
    0x0000001eu, 0x00000000u, 0x00040047u, 0x00000021u, 0x0000001eu, 0x00000001u, 0x00030047u, 0x0000002bu, 0x00000002u,
    0x00050048u, 0x0000002bu, 0x00000000u, 0x0000000bu, 0x00000000u, 0x00050048u, 0x0000002bu, 0x00000001u, 0x0000000bu,
    0x00000001u, 0x00050048u, 0x0000002bu, 0x00000002u, 0x0000000bu, 0x00000003u, 0x00050048u, 0x0000002bu, 0x00000003u,
    0x0000000bu, 0x00000004u, 0x00040047u, 0x0000003du, 0x0000001eu, 0x00000000u, 0x00040047u, 0x0000003fu, 0x0000001eu,
    0x00000002u, 0x00020013u, 0x00000002u, 0x00030021u, 0x00000003u, 0x00000002u, 0x00030016u, 0x00000006u, 0x00000020u,
    0x00040017u, 0x00000007u, 0x00000006u, 0x00000004u, 0x00040018u, 0x0000000au, 0x00000007u, 0x00000004u, 0x0005001eu,
    0x0000000bu, 0x0000000au, 0x0000000au, 0x00000006u, 0x00040020u, 0x0000000cu, 0x00000002u, 0x0000000bu, 0x0004003bu,
    0x0000000cu, 0x0000000du, 0x00000002u, 0x00040015u, 0x0000000eu, 0x00000020u, 0x00000001u, 0x0004002bu, 0x0000000eu,
    0x0000000fu, 0x00000000u, 0x00040020u, 0x00000010u, 0x00000002u, 0x0000000au, 0x00040017u, 0x00000013u, 0x00000006u,
    0x00000003u, 0x00040020u, 0x00000014u, 0x00000001u, 0x00000013u, 0x0004003bu, 0x00000014u, 0x00000015u, 0x00000001u,
    0x0004002bu, 0x00000006u, 0x00000017u, 0x3f800000u, 0x0004002bu, 0x0000000eu, 0x0000001eu, 0x00000001u, 0x0004003bu,
    0x00000014u, 0x00000021u, 0x00000001u, 0x00040015u, 0x00000028u, 0x00000020u, 0x00000000u, 0x0004002bu, 0x00000028u,
    0x00000029u, 0x00000001u, 0x0004001cu, 0x0000002au, 0x00000006u, 0x00000029u, 0x0006001eu, 0x0000002bu, 0x00000007u,
    0x00000006u, 0x0000002au, 0x0000002au, 0x00040020u, 0x0000002cu, 0x00000003u, 0x0000002bu, 0x0004003bu, 0x0000002cu,
    0x0000002du, 0x00000003u, 0x0004002bu, 0x0000000eu, 0x00000030u, 0x00000002u, 0x00040020u, 0x00000031u, 0x00000002u,
    0x00000006u, 0x0004002bu, 0x00000006u, 0x00000034u, 0x00000000u, 0x00040020u, 0x00000038u, 0x00000003u, 0x00000007u,
    0x0004002bu, 0x00000006u, 0x0000003au, 0x42000000u, 0x00040020u, 0x0000003bu, 0x00000003u, 0x00000006u, 0x0004003bu,
    0x00000038u, 0x0000003du, 0x00000003u, 0x00040020u, 0x0000003eu, 0x00000001u, 0x00000007u, 0x0004003bu, 0x0000003eu,
    0x0000003fu, 0x00000001u, 0x0004002bu, 0x00000006u, 0x00000042u, 0x3f59999au, 0x00050036u, 0x00000002u, 0x00000004u,
    0x00000000u, 0x00000003u, 0x000200f8u, 0x00000005u, 0x00050041u, 0x00000010u, 0x00000011u, 0x0000000du, 0x0000000fu,
    0x0004003du, 0x0000000au, 0x00000012u, 0x00000011u, 0x0004003du, 0x00000013u, 0x00000016u, 0x00000015u, 0x00050051u,
    0x00000006u, 0x00000018u, 0x00000016u, 0x00000000u, 0x00050051u, 0x00000006u, 0x00000019u, 0x00000016u, 0x00000001u,
    0x00050051u, 0x00000006u, 0x0000001au, 0x00000016u, 0x00000002u, 0x00070050u, 0x00000007u, 0x0000001bu, 0x00000018u,
    0x00000019u, 0x0000001au, 0x00000017u, 0x00050091u, 0x00000007u, 0x0000001cu, 0x00000012u, 0x0000001bu, 0x00050041u,
    0x00000010u, 0x0000001fu, 0x0000000du, 0x0000001eu, 0x0004003du, 0x0000000au, 0x00000020u, 0x0000001fu, 0x0004003du,
    0x00000013u, 0x00000022u, 0x00000021u, 0x00050051u, 0x00000006u, 0x00000023u, 0x00000022u, 0x00000000u, 0x00050051u,
    0x00000006u, 0x00000024u, 0x00000022u, 0x00000001u, 0x00050051u, 0x00000006u, 0x00000025u, 0x00000022u, 0x00000002u,
    0x00070050u, 0x00000007u, 0x00000026u, 0x00000023u, 0x00000024u, 0x00000025u, 0x00000017u, 0x00050091u, 0x00000007u,
    0x00000027u, 0x00000020u, 0x00000026u, 0x00050041u, 0x00000031u, 0x00000032u, 0x0000000du, 0x00000030u, 0x0004003du,
    0x00000006u, 0x00000033u, 0x00000032u, 0x0008000cu, 0x00000006u, 0x00000035u, 0x00000001u, 0x0000002bu, 0x00000033u,
    0x00000034u, 0x00000017u, 0x00070050u, 0x00000007u, 0x00000036u, 0x00000035u, 0x00000035u, 0x00000035u, 0x00000035u,
    0x0008000cu, 0x00000007u, 0x00000037u, 0x00000001u, 0x0000002eu, 0x0000001cu, 0x00000027u, 0x00000036u, 0x00050041u,
    0x00000038u, 0x00000039u, 0x0000002du, 0x0000000fu, 0x0003003eu, 0x00000039u, 0x00000037u, 0x00050041u, 0x0000003bu,
    0x0000003cu, 0x0000002du, 0x0000001eu, 0x0003003eu, 0x0000003cu, 0x0000003au, 0x0004003du, 0x00000007u, 0x00000040u,
    0x0000003fu, 0x00050051u, 0x00000006u, 0x00000043u, 0x00000040u, 0x00000000u, 0x00050051u, 0x00000006u, 0x00000044u,
    0x00000040u, 0x00000001u, 0x00050051u, 0x00000006u, 0x00000045u, 0x00000040u, 0x00000002u, 0x00070050u, 0x00000007u,
    0x00000046u, 0x00000043u, 0x00000044u, 0x00000045u, 0x00000042u, 0x0003003eu, 0x0000003du, 0x00000046u, 0x000100fdu,
    0x00010038u,
};

static constexpr uint32_t kGlobeFragSpv[] = {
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

struct GlobeUboData {
    float matrixMerc[16];
    float matrixEcef[16];
    float transition;
    float pad[3];
};

struct GlobePipelines {
    VkPipeline simpleTriangles = VK_NULL_HANDLE;
    VkPipeline globeTriangles = VK_NULL_HANDLE;
    VkPipeline globePoints = VK_NULL_HANDLE;
};

struct GlobeState {
    VulkanDeviceProcs procs{};
    VkDevice device = VK_NULL_HANDLE;
    VkShaderModule simpleVertShader = VK_NULL_HANDLE;
    VkShaderModule globeVertShader = VK_NULL_HANDLE;
    VkShaderModule fragShader = VK_NULL_HANDLE;
    VkPipelineLayout simpleLayout = VK_NULL_HANDLE;
    VkDescriptorSetLayout globeSetLayout = VK_NULL_HANDLE;
    VkPipelineLayout globeLayout = VK_NULL_HANDLE;
    VkDescriptorPool descriptorPool = VK_NULL_HANDLE;
    std::vector<VkDescriptorSet> descriptorSets;
    uint32_t uboStride = 256;
    uint32_t cubeVertexCount = 0;
    uint32_t pointCount = 0;

    VulkanHostBuffer staticCubePos;
    VulkanHostBuffer deformedCubeEcef;
    VulkanHostBuffer cubeColor;
    std::vector<VulkanHostBuffer> pointsMerc;
    std::vector<VulkanHostBuffer> pointsEcef;
    std::vector<VulkanHostBuffer> uboBuffers;
    std::unordered_map<uint32_t, GlobePipelines> pipelines;

    ~GlobeState() {
        if (device == VK_NULL_HANDLE) {
            return;
        }
        for (auto& [key, set] : pipelines) {
            if (set.simpleTriangles != VK_NULL_HANDLE) {
                procs.vkDestroyPipeline(device, set.simpleTriangles, nullptr);
            }
            if (set.globeTriangles != VK_NULL_HANDLE) {
                procs.vkDestroyPipeline(device, set.globeTriangles, nullptr);
            }
            if (set.globePoints != VK_NULL_HANDLE) {
                procs.vkDestroyPipeline(device, set.globePoints, nullptr);
            }
        }
        pipelines.clear();
        for (auto& b : pointsMerc) {
            b.destroy(procs, device);
        }
        for (auto& b : pointsEcef) {
            b.destroy(procs, device);
        }
        for (auto& b : uboBuffers) {
            b.destroy(procs, device);
        }
        staticCubePos.destroy(procs, device);
        deformedCubeEcef.destroy(procs, device);
        cubeColor.destroy(procs, device);
        if (descriptorPool != VK_NULL_HANDLE) {
            procs.vkDestroyDescriptorPool(device, descriptorPool, nullptr);
        }
        if (globeLayout != VK_NULL_HANDLE) {
            procs.vkDestroyPipelineLayout(device, globeLayout, nullptr);
        }
        if (globeSetLayout != VK_NULL_HANDLE) {
            procs.vkDestroyDescriptorSetLayout(device, globeSetLayout, nullptr);
        }
        if (simpleLayout != VK_NULL_HANDLE) {
            procs.vkDestroyPipelineLayout(device, simpleLayout, nullptr);
        }
        if (simpleVertShader != VK_NULL_HANDLE) {
            procs.vkDestroyShaderModule(device, simpleVertShader, nullptr);
        }
        if (globeVertShader != VK_NULL_HANDLE) {
            procs.vkDestroyShaderModule(device, globeVertShader, nullptr);
        }
        if (fragShader != VK_NULL_HANDLE) {
            procs.vkDestroyShaderModule(device, fragShader, nullptr);
        }
    }
};

VkPipeline buildGlobePipeline(GlobeState& state,
                              VkShaderModule vertShader,
                              VkPipelineLayout layout,
                              const VkVertexInputBindingDescription* bindings,
                              uint32_t bindingCount,
                              const VkVertexInputAttributeDescription* attrs,
                              uint32_t attrCount,
                              VkPrimitiveTopology topology,
                              VkCullModeFlags cullMode,
                              VkRenderPass renderPass,
                              uint32_t subpass,
                              uint32_t colorAttachmentCount,
                              uint32_t sampleCount) {
    VkPipelineShaderStageCreateInfo stages[2]{};
    stages[0].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    stages[0].stage = VK_SHADER_STAGE_VERTEX_BIT;
    stages[0].module = vertShader;
    stages[0].pName = "main";
    stages[1].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    stages[1].stage = VK_SHADER_STAGE_FRAGMENT_BIT;
    stages[1].module = state.fragShader;
    stages[1].pName = "main";

    VkPipelineVertexInputStateCreateInfo vertexInput{};
    vertexInput.sType = VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO;
    vertexInput.vertexBindingDescriptionCount = bindingCount;
    vertexInput.pVertexBindingDescriptions = bindings;
    vertexInput.vertexAttributeDescriptionCount = attrCount;
    vertexInput.pVertexAttributeDescriptions = attrs;

    VkPipelineInputAssemblyStateCreateInfo inputAssembly{};
    inputAssembly.sType = VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO;
    inputAssembly.topology = topology;

    VkPipelineViewportStateCreateInfo viewportState{};
    viewportState.sType = VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO;
    viewportState.viewportCount = 1;
    viewportState.scissorCount = 1;

    VkPipelineRasterizationStateCreateInfo rasterizer{};
    rasterizer.sType = VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO;
    rasterizer.polygonMode = VK_POLYGON_MODE_FILL;
    rasterizer.cullMode = cullMode;
    rasterizer.frontFace = VK_FRONT_FACE_COUNTER_CLOCKWISE;
    rasterizer.lineWidth = 1.0f;

    VkPipelineMultisampleStateCreateInfo multisampling{};
    multisampling.sType = VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO;
    multisampling.rasterizationSamples = static_cast<VkSampleCountFlagBits>(sampleCount > 0 ? sampleCount : 1);

    VkPipelineDepthStencilStateCreateInfo depthStencil{};
    depthStencil.sType = VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO;
    depthStencil.depthTestEnable = VK_TRUE;
    depthStencil.depthWriteEnable = VK_TRUE;
    depthStencil.depthCompareOp = VK_COMPARE_OP_LESS;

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
    pipelineInfo.layout = layout;
    pipelineInfo.renderPass = renderPass;
    pipelineInfo.subpass = subpass;

    VkPipeline pipeline = VK_NULL_HANDLE;
    if (state.procs.vkCreateGraphicsPipelines(state.device, VK_NULL_HANDLE, 1, &pipelineInfo, nullptr, &pipeline) !=
        VK_SUCCESS) {
        return VK_NULL_HANDLE;
    }
    return pipeline;
}

const GlobePipelines* getOrCreatePipelines(GlobeState& state,
                                           VkRenderPass renderPass,
                                           uint32_t subpass,
                                           uint32_t genId,
                                           uint32_t colorAttachmentCount,
                                           uint32_t sampleCount) {
    auto it = state.pipelines.find(genId);
    if (it != state.pipelines.end()) {
        return &it->second;
    }

    GlobePipelines set{};
    {
        VkVertexInputBindingDescription bindings[2]{};
        bindings[0] = {0, 3 * sizeof(float), VK_VERTEX_INPUT_RATE_VERTEX};
        bindings[1] = {1, sizeof(uint32_t), VK_VERTEX_INPUT_RATE_VERTEX};
        VkVertexInputAttributeDescription attrs[2]{};
        attrs[0] = {0, 0, VK_FORMAT_R32G32B32_SFLOAT, 0};
        attrs[1] = {1, 1, VK_FORMAT_R8G8B8A8_UNORM, 0};
        set.simpleTriangles = buildGlobePipeline(state,
                                                 state.simpleVertShader,
                                                 state.simpleLayout,
                                                 bindings,
                                                 2,
                                                 attrs,
                                                 2,
                                                 VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST,
                                                 VK_CULL_MODE_BACK_BIT,
                                                 renderPass,
                                                 subpass,
                                                 colorAttachmentCount,
                                                 sampleCount);
    }
    {
        VkVertexInputBindingDescription bindings[3]{};
        bindings[0] = {0, 3 * sizeof(float), VK_VERTEX_INPUT_RATE_VERTEX};
        bindings[1] = {1, 3 * sizeof(float), VK_VERTEX_INPUT_RATE_VERTEX};
        bindings[2] = {2, sizeof(uint32_t), VK_VERTEX_INPUT_RATE_VERTEX};
        VkVertexInputAttributeDescription attrs[3]{};
        attrs[0] = {0, 0, VK_FORMAT_R32G32B32_SFLOAT, 0};
        attrs[1] = {1, 1, VK_FORMAT_R32G32B32_SFLOAT, 0};
        attrs[2] = {2, 2, VK_FORMAT_R8G8B8A8_UNORM, 0};
        set.globeTriangles = buildGlobePipeline(state,
                                                state.globeVertShader,
                                                state.globeLayout,
                                                bindings,
                                                3,
                                                attrs,
                                                3,
                                                VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST,
                                                VK_CULL_MODE_BACK_BIT,
                                                renderPass,
                                                subpass,
                                                colorAttachmentCount,
                                                sampleCount);
        set.globePoints = buildGlobePipeline(state,
                                             state.globeVertShader,
                                             state.globeLayout,
                                             bindings,
                                             3,
                                             attrs,
                                             3,
                                             VK_PRIMITIVE_TOPOLOGY_POINT_LIST,
                                             VK_CULL_MODE_NONE,
                                             renderPass,
                                             subpass,
                                             colorAttachmentCount,
                                             sampleCount);
    }

    if (set.simpleTriangles == VK_NULL_HANDLE || set.globeTriangles == VK_NULL_HANDLE ||
        set.globePoints == VK_NULL_HANDLE) {
        if (set.simpleTriangles != VK_NULL_HANDLE) {
            state.procs.vkDestroyPipeline(state.device, set.simpleTriangles, nullptr);
        }
        if (set.globeTriangles != VK_NULL_HANDLE) {
            state.procs.vkDestroyPipeline(state.device, set.globeTriangles, nullptr);
        }
        if (set.globePoints != VK_NULL_HANDLE) {
            state.procs.vkDestroyPipeline(state.device, set.globePoints, nullptr);
        }
        return nullptr;
    }

    auto [inserted, _] = state.pipelines.emplace(genId, set);
    return &inserted->second;
}

jlong JNICALL nativeInitialize(JNIEnv* env,
                               jobject,
                               jlong instanceHandle,
                               jlong physicalDeviceHandle,
                               jlong deviceHandle,
                               jlong getInstanceProcAddrHandle,
                               jint numFramesInFlight,
                               jfloatArray staticCubeVertsArr,
                               jfloatArray deformedCubeEcefArr,
                               jintArray cubeColorsArr,
                               jint simulatedPointCount) {
    auto instance = jlongToVkHandle<VkInstance>(instanceHandle);
    auto physicalDevice = jlongToVkHandle<VkPhysicalDevice>(physicalDeviceHandle);
    auto device = jlongToVkHandle<VkDevice>(deviceHandle);
    auto gipa = jlongToVkHandle<PFN_vkGetInstanceProcAddr>(getInstanceProcAddrHandle);

    auto* state = new GlobeState();
    if (!state->procs.load(instance, device, gipa) || !state->procs.vkGetPhysicalDeviceMemoryProperties ||
        !state->procs.vkCreateDescriptorSetLayout || !state->procs.vkCreateDescriptorPool ||
        !state->procs.vkAllocateDescriptorSets || !state->procs.vkUpdateDescriptorSets ||
        !state->procs.vkCmdBindDescriptorSets) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "Failed to load Vulkan procs");
        delete state;
        return 0;
    }
    state->device = device;

    auto createShader = [&](const uint32_t* code, size_t size, VkShaderModule& out) -> bool {
        VkShaderModuleCreateInfo info{};
        info.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
        info.codeSize = size;
        info.pCode = code;
        return state->procs.vkCreateShaderModule(device, &info, nullptr, &out) == VK_SUCCESS;
    };
    if (!createShader(kGlobeSimpleVertSpv, sizeof(kGlobeSimpleVertSpv), state->simpleVertShader) ||
        !createShader(kGlobeTransitionVertSpv, sizeof(kGlobeTransitionVertSpv), state->globeVertShader) ||
        !createShader(kGlobeFragSpv, sizeof(kGlobeFragSpv), state->fragShader)) {
        delete state;
        return 0;
    }

    // Simple pipeline layout: 64-byte mat4 push constant.
    VkPushConstantRange simplePush{};
    simplePush.stageFlags = VK_SHADER_STAGE_VERTEX_BIT;
    simplePush.offset = 0;
    simplePush.size = 16 * sizeof(float);
    VkPipelineLayoutCreateInfo simpleLayoutInfo{};
    simpleLayoutInfo.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
    simpleLayoutInfo.pushConstantRangeCount = 1;
    simpleLayoutInfo.pPushConstantRanges = &simplePush;
    if (state->procs.vkCreatePipelineLayout(device, &simpleLayoutInfo, nullptr, &state->simpleLayout) != VK_SUCCESS) {
        delete state;
        return 0;
    }

    // Globe pipeline layout: set 0 binding 0 dynamic UBO.
    VkDescriptorSetLayoutBinding uboBinding{};
    uboBinding.binding = 0;
    uboBinding.descriptorType = VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC;
    uboBinding.descriptorCount = 1;
    uboBinding.stageFlags = VK_SHADER_STAGE_VERTEX_BIT;
    VkDescriptorSetLayoutCreateInfo dslInfo{};
    dslInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
    dslInfo.bindingCount = 1;
    dslInfo.pBindings = &uboBinding;
    if (state->procs.vkCreateDescriptorSetLayout(device, &dslInfo, nullptr, &state->globeSetLayout) != VK_SUCCESS) {
        delete state;
        return 0;
    }
    VkPipelineLayoutCreateInfo globeLayoutInfo{};
    globeLayoutInfo.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
    globeLayoutInfo.setLayoutCount = 1;
    globeLayoutInfo.pSetLayouts = &state->globeSetLayout;
    if (state->procs.vkCreatePipelineLayout(device, &globeLayoutInfo, nullptr, &state->globeLayout) != VK_SUCCESS) {
        delete state;
        return 0;
    }

    VkPhysicalDeviceMemoryProperties memProps{};
    state->procs.vkGetPhysicalDeviceMemoryProperties(physicalDevice, &memProps);
    uint32_t minAlign = 256;
    if (state->procs.vkGetPhysicalDeviceProperties) {
        VkPhysicalDeviceProperties devProps{};
        state->procs.vkGetPhysicalDeviceProperties(physicalDevice, &devProps);
        minAlign = std::max(minAlign, static_cast<uint32_t>(devProps.limits.minUniformBufferOffsetAlignment));
    }
    state->uboStride = ((static_cast<uint32_t>(sizeof(GlobeUboData)) + minAlign - 1) / minAlign) * minAlign;

    // Upload static cube buffers.
    const jsize staticFloatsLen = env->GetArrayLength(staticCubeVertsArr);
    const jsize ecefFloatsLen = env->GetArrayLength(deformedCubeEcefArr);
    const jsize colorsLen = env->GetArrayLength(cubeColorsArr);
    state->cubeVertexCount = static_cast<uint32_t>(staticFloatsLen / 3);
    state->pointCount = static_cast<uint32_t>(std::max(simulatedPointCount, 1));

    if (!state->staticCubePos.create(state->procs,
                                     device,
                                     memProps,
                                     static_cast<VkDeviceSize>(staticFloatsLen) * sizeof(float),
                                     VK_BUFFER_USAGE_VERTEX_BUFFER_BIT) ||
        !state->deformedCubeEcef.create(state->procs,
                                        device,
                                        memProps,
                                        static_cast<VkDeviceSize>(ecefFloatsLen) * sizeof(float),
                                        VK_BUFFER_USAGE_VERTEX_BUFFER_BIT) ||
        !state->cubeColor.create(state->procs,
                                 device,
                                 memProps,
                                 static_cast<VkDeviceSize>(colorsLen) * sizeof(uint32_t),
                                 VK_BUFFER_USAGE_VERTEX_BUFFER_BIT)) {
        delete state;
        return 0;
    }

    jfloat* staticPtr = env->GetFloatArrayElements(staticCubeVertsArr, nullptr);
    state->staticCubePos.upload(staticPtr, static_cast<size_t>(staticFloatsLen) * sizeof(float));
    env->ReleaseFloatArrayElements(staticCubeVertsArr, staticPtr, JNI_ABORT);

    jfloat* ecefPtr = env->GetFloatArrayElements(deformedCubeEcefArr, nullptr);
    state->deformedCubeEcef.upload(ecefPtr, static_cast<size_t>(ecefFloatsLen) * sizeof(float));
    env->ReleaseFloatArrayElements(deformedCubeEcefArr, ecefPtr, JNI_ABORT);

    jint* colorPtr = env->GetIntArrayElements(cubeColorsArr, nullptr);
    state->cubeColor.upload(colorPtr, static_cast<size_t>(colorsLen) * sizeof(uint32_t));
    env->ReleaseIntArrayElements(cubeColorsArr, colorPtr, JNI_ABORT);

    // Per-frame ring buffers & descriptor sets.
    const uint32_t ringSize = static_cast<uint32_t>(std::clamp(numFramesInFlight, 1, 8));
    state->pointsMerc.resize(ringSize);
    state->pointsEcef.resize(ringSize);
    state->uboBuffers.resize(ringSize);

    VkDescriptorPoolSize poolSize{};
    poolSize.type = VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC;
    poolSize.descriptorCount = ringSize;
    VkDescriptorPoolCreateInfo poolInfo{};
    poolInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
    poolInfo.maxSets = ringSize;
    poolInfo.poolSizeCount = 1;
    poolInfo.pPoolSizes = &poolSize;
    if (state->procs.vkCreateDescriptorPool(device, &poolInfo, nullptr, &state->descriptorPool) != VK_SUCCESS) {
        delete state;
        return 0;
    }

    std::vector<VkDescriptorSetLayout> setLayouts(ringSize, state->globeSetLayout);
    state->descriptorSets.resize(ringSize, VK_NULL_HANDLE);
    VkDescriptorSetAllocateInfo dsAlloc{};
    dsAlloc.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
    dsAlloc.descriptorPool = state->descriptorPool;
    dsAlloc.descriptorSetCount = ringSize;
    dsAlloc.pSetLayouts = setLayouts.data();
    if (state->procs.vkAllocateDescriptorSets(device, &dsAlloc, state->descriptorSets.data()) != VK_SUCCESS) {
        delete state;
        return 0;
    }

    const VkDeviceSize pointsBytes = static_cast<VkDeviceSize>(state->pointCount) * 3 * sizeof(float);
    for (uint32_t i = 0; i < ringSize; ++i) {
        if (!state->pointsMerc[i].create(
                state->procs, device, memProps, pointsBytes, VK_BUFFER_USAGE_VERTEX_BUFFER_BIT) ||
            !state->pointsEcef[i].create(
                state->procs, device, memProps, pointsBytes, VK_BUFFER_USAGE_VERTEX_BUFFER_BIT) ||
            !state->uboBuffers[i].create(
                state->procs, device, memProps, 2 * state->uboStride, VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT)) {
            delete state;
            return 0;
        }

        VkDescriptorBufferInfo bufInfo{};
        bufInfo.buffer = state->uboBuffers[i].buffer;
        bufInfo.offset = 0;
        bufInfo.range = sizeof(GlobeUboData);
        VkWriteDescriptorSet write{};
        write.sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
        write.dstSet = state->descriptorSets[i];
        write.dstBinding = 0;
        write.descriptorCount = 1;
        write.descriptorType = VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC;
        write.pBufferInfo = &bufInfo;
        state->procs.vkUpdateDescriptorSets(device, 1, &write, 0, nullptr);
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
                          jfloatArray simpleMatricesArr,
                          jint simpleCubeCount,
                          jfloatArray deformedMercWvpArr,
                          jfloatArray deformedGlobeWvpArr,
                          jfloatArray pointsMercWvpArr,
                          jfloatArray pointsGlobeWvpArr,
                          jfloat transitionPhase,
                          jfloatArray pointsMercDataArr,
                          jfloatArray pointsEcefDataArr) {
    if (stateHandle == 0) {
        return;
    }
    auto* state = reinterpret_cast<GlobeState*>(static_cast<uintptr_t>(stateHandle));
    if (state->uboBuffers.empty()) {
        return;
    }

    auto cmdBuf = jlongToVkHandle<VkCommandBuffer>(cmdBufHandle);
    auto renderPass = jlongToVkHandle<VkRenderPass>(renderPassHandle);
    auto framebuffer = jlongToVkHandle<VkFramebuffer>(framebufferHandle);

    const GlobePipelines* pipes = getOrCreatePipelines(*state,
                                                       renderPass,
                                                       static_cast<uint32_t>(subpass),
                                                       static_cast<uint32_t>(genId),
                                                       static_cast<uint32_t>(colorAttachmentCount),
                                                       static_cast<uint32_t>(sampleCount));
    if (!pipes) {
        return;
    }

    const uint32_t slot = static_cast<uint32_t>(frameIndex) % static_cast<uint32_t>(state->uboBuffers.size());

    // Upload UBOs for deformed cube (offset 0) and moving points (offset uboStride).
    GlobeUboData ubo{};
    ubo.transition = transitionPhase;
    env->GetFloatArrayRegion(deformedMercWvpArr, 0, 16, ubo.matrixMerc);
    env->GetFloatArrayRegion(deformedGlobeWvpArr, 0, 16, ubo.matrixEcef);
    state->uboBuffers[slot].upload(&ubo, sizeof(ubo), 0);

    env->GetFloatArrayRegion(pointsMercWvpArr, 0, 16, ubo.matrixMerc);
    env->GetFloatArrayRegion(pointsGlobeWvpArr, 0, 16, ubo.matrixEcef);
    state->uboBuffers[slot].upload(&ubo, sizeof(ubo), state->uboStride);

    // Upload dynamic wave points for this frame.
    const jsize pointsFloats = static_cast<jsize>(state->pointCount * 3);
    jfloat* mercPtr = env->GetFloatArrayElements(pointsMercDataArr, nullptr);
    state->pointsMerc[slot].upload(mercPtr, static_cast<size_t>(pointsFloats) * sizeof(float));
    env->ReleaseFloatArrayElements(pointsMercDataArr, mercPtr, JNI_ABORT);

    jfloat* ecefPtr = env->GetFloatArrayElements(pointsEcefDataArr, nullptr);
    state->pointsEcef[slot].upload(ecefPtr, static_cast<size_t>(pointsFloats) * sizeof(float));
    env->ReleaseFloatArrayElements(pointsEcefDataArr, ecefPtr, JNI_ABORT);

    VkRect2D scissor{};
    scissor.offset = {scX, scY};
    scissor.extent = {static_cast<uint32_t>(scW), static_cast<uint32_t>(scH)};

    VkViewport vp{};
    vp.x = vpX;
    vp.y = vpY;
    vp.width = vpW;
    vp.height = vpH;
    vp.minDepth = depthRangeMin;
    vp.maxDepth = depthRangeMax;

    VkRenderPassBeginInfo rpBegin{};
    rpBegin.sType = VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO;
    rpBegin.renderPass = renderPass;
    rpBegin.framebuffer = framebuffer;
    rpBegin.renderArea = scissor;
    state->procs.vkCmdBeginRenderPass(cmdBuf, &rpBegin, VK_SUBPASS_CONTENTS_INLINE);

    state->procs.vkCmdSetViewport(cmdBuf, 0, 1, &vp);
    state->procs.vkCmdSetScissor(cmdBuf, 0, 1, &scissor);

    // 1 & 2: Metric and pixel cubes.
    if (simpleCubeCount > 0 && simpleMatricesArr) {
        state->procs.vkCmdBindPipeline(cmdBuf, VK_PIPELINE_BIND_POINT_GRAPHICS, pipes->simpleTriangles);
        VkBuffer simpleVbs[2] = {state->staticCubePos.buffer, state->cubeColor.buffer};
        VkDeviceSize simpleOffsets[2] = {0, 0};
        state->procs.vkCmdBindVertexBuffers(cmdBuf, 0, 2, simpleVbs, simpleOffsets);

        jfloat* matrices = env->GetFloatArrayElements(simpleMatricesArr, nullptr);
        for (jint i = 0; i < simpleCubeCount; ++i) {
            state->procs.vkCmdPushConstants(
                cmdBuf, state->simpleLayout, VK_SHADER_STAGE_VERTEX_BIT, 0, 16 * sizeof(float), matrices + i * 16);
            state->procs.vkCmdDraw(cmdBuf, state->cubeVertexCount, 1, 0, 0);
        }
        env->ReleaseFloatArrayElements(simpleMatricesArr, matrices, JNI_ABORT);
    }

    // 3: Deformed cube over New York.
    {
        state->procs.vkCmdBindPipeline(cmdBuf, VK_PIPELINE_BIND_POINT_GRAPHICS, pipes->globeTriangles);
        uint32_t dynamicOffset = 0;
        state->procs.vkCmdBindDescriptorSets(cmdBuf,
                                             VK_PIPELINE_BIND_POINT_GRAPHICS,
                                             state->globeLayout,
                                             0,
                                             1,
                                             &state->descriptorSets[slot],
                                             1,
                                             &dynamicOffset);
        VkBuffer deformedVbs[3] = {
            state->staticCubePos.buffer, state->deformedCubeEcef.buffer, state->cubeColor.buffer};
        VkDeviceSize deformedOffsets[3] = {0, 0, 0};
        state->procs.vkCmdBindVertexBuffers(cmdBuf, 0, 3, deformedVbs, deformedOffsets);
        state->procs.vkCmdDraw(cmdBuf, state->cubeVertexCount, 1, 0, 0);
    }

    // 4: Animated wave points (Cape Town -> Tokyo).
    {
        state->procs.vkCmdBindPipeline(cmdBuf, VK_PIPELINE_BIND_POINT_GRAPHICS, pipes->globePoints);
        uint32_t dynamicOffset = state->uboStride;
        state->procs.vkCmdBindDescriptorSets(cmdBuf,
                                             VK_PIPELINE_BIND_POINT_GRAPHICS,
                                             state->globeLayout,
                                             0,
                                             1,
                                             &state->descriptorSets[slot],
                                             1,
                                             &dynamicOffset);
        VkBuffer pointVbs[3] = {
            state->pointsMerc[slot].buffer, state->pointsEcef[slot].buffer, state->cubeColor.buffer};
        VkDeviceSize pointOffsets[3] = {0, 0, 0};
        state->procs.vkCmdBindVertexBuffers(cmdBuf, 0, 3, pointVbs, pointOffsets);
        state->procs.vkCmdDraw(cmdBuf, state->pointCount, 1, 0, 0);
    }

    state->procs.vkCmdEndRenderPass(cmdBuf);
}

void JNICALL nativeDeinitialize(JNIEnv*, jobject, jlong stateHandle) {
    delete reinterpret_cast<GlobeState*>(static_cast<uintptr_t>(stateHandle));
}

} // namespace

bool registerVulkanGlobeHostNatives(JNIEnv* env) {
    jclass cls = env->FindClass("com/mapbox/maps/testapp/examples/customlayer/globe/VulkanGlobeCustomLayerHost");
    if (!cls) {
        return false;
    }
    const JNINativeMethod methods[] = {
        {"nativeInitialize", "(JJJJI[F[F[II)J", reinterpret_cast<void*>(&nativeInitialize)},
        {"nativeRender", "(JJJJIIIIIFFFFFFIIII[FI[F[F[F[FF[F[F)V", reinterpret_cast<void*>(&nativeRender)},
        {"nativeDeinitialize", "(J)V", reinterpret_cast<void*>(&nativeDeinitialize)},
    };
    const bool ok = env->RegisterNatives(cls, methods, sizeof(methods) / sizeof(JNINativeMethod)) >= 0;
    env->DeleteLocalRef(cls);
    return ok;
}

} // namespace mapbox::example::vulkan
