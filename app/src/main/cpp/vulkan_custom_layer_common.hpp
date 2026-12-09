#pragma once

#define VK_NO_PROTOTYPES
#include <jni.h>

#include <android/log.h>
#include <cstdint>
#include <cstring>
#include <type_traits>
#include <vulkan/vulkan.h>

namespace mapbox::example::vulkan {

template <typename T>
inline T jlongToVkHandle(jlong handle) {
    if constexpr (std::is_pointer_v<T>) {
        return reinterpret_cast<T>(static_cast<uintptr_t>(handle));
    } else {
        return static_cast<T>(static_cast<uint64_t>(handle));
    }
}

struct VulkanDeviceProcs {
    PFN_vkGetPhysicalDeviceMemoryProperties vkGetPhysicalDeviceMemoryProperties = nullptr;
    PFN_vkGetPhysicalDeviceProperties vkGetPhysicalDeviceProperties = nullptr;
    PFN_vkCreateShaderModule vkCreateShaderModule = nullptr;
    PFN_vkDestroyShaderModule vkDestroyShaderModule = nullptr;
    PFN_vkCreatePipelineLayout vkCreatePipelineLayout = nullptr;
    PFN_vkDestroyPipelineLayout vkDestroyPipelineLayout = nullptr;
    PFN_vkCreateGraphicsPipelines vkCreateGraphicsPipelines = nullptr;
    PFN_vkDestroyPipeline vkDestroyPipeline = nullptr;
    PFN_vkCreateBuffer vkCreateBuffer = nullptr;
    PFN_vkDestroyBuffer vkDestroyBuffer = nullptr;
    PFN_vkGetBufferMemoryRequirements vkGetBufferMemoryRequirements = nullptr;
    PFN_vkAllocateMemory vkAllocateMemory = nullptr;
    PFN_vkFreeMemory vkFreeMemory = nullptr;
    PFN_vkBindBufferMemory vkBindBufferMemory = nullptr;
    PFN_vkMapMemory vkMapMemory = nullptr;
    PFN_vkUnmapMemory vkUnmapMemory = nullptr;
    PFN_vkCreateDescriptorSetLayout vkCreateDescriptorSetLayout = nullptr;
    PFN_vkDestroyDescriptorSetLayout vkDestroyDescriptorSetLayout = nullptr;
    PFN_vkCreateDescriptorPool vkCreateDescriptorPool = nullptr;
    PFN_vkDestroyDescriptorPool vkDestroyDescriptorPool = nullptr;
    PFN_vkAllocateDescriptorSets vkAllocateDescriptorSets = nullptr;
    PFN_vkUpdateDescriptorSets vkUpdateDescriptorSets = nullptr;
    PFN_vkCmdBeginRenderPass vkCmdBeginRenderPass = nullptr;
    PFN_vkCmdEndRenderPass vkCmdEndRenderPass = nullptr;
    PFN_vkCmdBindPipeline vkCmdBindPipeline = nullptr;
    PFN_vkCmdBindDescriptorSets vkCmdBindDescriptorSets = nullptr;
    PFN_vkCmdSetViewport vkCmdSetViewport = nullptr;
    PFN_vkCmdSetScissor vkCmdSetScissor = nullptr;
    PFN_vkCmdPushConstants vkCmdPushConstants = nullptr;
    PFN_vkCmdBindVertexBuffers vkCmdBindVertexBuffers = nullptr;
    PFN_vkCmdDraw vkCmdDraw = nullptr;

    bool load(VkInstance instance, VkDevice device, PFN_vkGetInstanceProcAddr gipa) {
        if (!instance || !device || !gipa) {
            return false;
        }
        vkGetPhysicalDeviceMemoryProperties = reinterpret_cast<PFN_vkGetPhysicalDeviceMemoryProperties>(
            gipa(instance, "vkGetPhysicalDeviceMemoryProperties"));
        vkGetPhysicalDeviceProperties =
            reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(gipa(instance, "vkGetPhysicalDeviceProperties"));
        auto gdpa = reinterpret_cast<PFN_vkGetDeviceProcAddr>(gipa(instance, "vkGetDeviceProcAddr"));
        if (!gdpa) {
            return false;
        }

#define LOAD_DEV(name) name = reinterpret_cast<PFN_##name>(gdpa(device, #name))
        LOAD_DEV(vkCreateShaderModule);
        LOAD_DEV(vkDestroyShaderModule);
        LOAD_DEV(vkCreatePipelineLayout);
        LOAD_DEV(vkDestroyPipelineLayout);
        LOAD_DEV(vkCreateGraphicsPipelines);
        LOAD_DEV(vkDestroyPipeline);
        LOAD_DEV(vkCreateBuffer);
        LOAD_DEV(vkDestroyBuffer);
        LOAD_DEV(vkGetBufferMemoryRequirements);
        LOAD_DEV(vkAllocateMemory);
        LOAD_DEV(vkFreeMemory);
        LOAD_DEV(vkBindBufferMemory);
        LOAD_DEV(vkMapMemory);
        LOAD_DEV(vkUnmapMemory);
        LOAD_DEV(vkCreateDescriptorSetLayout);
        LOAD_DEV(vkDestroyDescriptorSetLayout);
        LOAD_DEV(vkCreateDescriptorPool);
        LOAD_DEV(vkDestroyDescriptorPool);
        LOAD_DEV(vkAllocateDescriptorSets);
        LOAD_DEV(vkUpdateDescriptorSets);
        LOAD_DEV(vkCmdBeginRenderPass);
        LOAD_DEV(vkCmdEndRenderPass);
        LOAD_DEV(vkCmdBindPipeline);
        LOAD_DEV(vkCmdBindDescriptorSets);
        LOAD_DEV(vkCmdSetViewport);
        LOAD_DEV(vkCmdSetScissor);
        LOAD_DEV(vkCmdPushConstants);
        LOAD_DEV(vkCmdBindVertexBuffers);
        LOAD_DEV(vkCmdDraw);
#undef LOAD_DEV

        return vkCreateShaderModule && vkDestroyShaderModule && vkCreatePipelineLayout && vkDestroyPipelineLayout &&
               vkCreateGraphicsPipelines && vkDestroyPipeline && vkCreateBuffer && vkDestroyBuffer &&
               vkGetBufferMemoryRequirements && vkAllocateMemory && vkFreeMemory && vkBindBufferMemory && vkMapMemory &&
               vkUnmapMemory && vkCmdBeginRenderPass && vkCmdEndRenderPass && vkCmdBindPipeline && vkCmdSetViewport &&
               vkCmdSetScissor && vkCmdPushConstants && vkCmdBindVertexBuffers && vkCmdDraw;
    }
};

inline uint32_t findMemoryType(const VkPhysicalDeviceMemoryProperties& memProps,
                               uint32_t typeFilter,
                               VkMemoryPropertyFlags properties) {
    for (uint32_t i = 0; i < memProps.memoryTypeCount; ++i) {
        if ((typeFilter & (1u << i)) && (memProps.memoryTypes[i].propertyFlags & properties) == properties) {
            return i;
        }
    }
    return UINT32_MAX;
}

struct VulkanHostBuffer {
    VkBuffer buffer = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    void* mapped = nullptr;
    VkDeviceSize size = 0;

    bool create(const VulkanDeviceProcs& procs,
                VkDevice device,
                const VkPhysicalDeviceMemoryProperties& memProps,
                VkDeviceSize byteSize,
                VkBufferUsageFlags usage) {
        size = byteSize;
        VkBufferCreateInfo bufInfo{};
        bufInfo.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
        bufInfo.size = byteSize;
        bufInfo.usage = usage;
        bufInfo.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        if (procs.vkCreateBuffer(device, &bufInfo, nullptr, &buffer) != VK_SUCCESS) {
            return false;
        }

        VkMemoryRequirements memReq{};
        procs.vkGetBufferMemoryRequirements(device, buffer, &memReq);

        const uint32_t memTypeIndex =
            findMemoryType(memProps,
                           memReq.memoryTypeBits,
                           VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
        if (memTypeIndex == UINT32_MAX) {
            destroy(procs, device);
            return false;
        }

        VkMemoryAllocateInfo allocInfo{};
        allocInfo.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
        allocInfo.allocationSize = memReq.size;
        allocInfo.memoryTypeIndex = memTypeIndex;
        if (procs.vkAllocateMemory(device, &allocInfo, nullptr, &memory) != VK_SUCCESS) {
            destroy(procs, device);
            return false;
        }

        if (procs.vkBindBufferMemory(device, buffer, memory, 0) != VK_SUCCESS) {
            destroy(procs, device);
            return false;
        }

        if (procs.vkMapMemory(device, memory, 0, byteSize, 0, &mapped) != VK_SUCCESS) {
            destroy(procs, device);
            return false;
        }
        return true;
    }

    void upload(const void* data, size_t byteSize, size_t offset = 0) const {
        if (mapped && data && offset + byteSize <= size) {
            std::memcpy(static_cast<uint8_t*>(mapped) + offset, data, byteSize);
        }
    }

    void destroy(const VulkanDeviceProcs& procs, VkDevice device) {
        if (mapped && memory != VK_NULL_HANDLE) {
            procs.vkUnmapMemory(device, memory);
            mapped = nullptr;
        }
        if (buffer != VK_NULL_HANDLE) {
            procs.vkDestroyBuffer(device, buffer, nullptr);
            buffer = VK_NULL_HANDLE;
        }
        if (memory != VK_NULL_HANDLE) {
            procs.vkFreeMemory(device, memory, nullptr);
            memory = VK_NULL_HANDLE;
        }
        size = 0;
    }
};

bool registerVulkanNativeHostNatives(JNIEnv* env);
bool registerVulkanTriangleHostNatives(JNIEnv* env);
bool registerVulkanGlobeHostNatives(JNIEnv* env);

} // namespace mapbox::example::vulkan
