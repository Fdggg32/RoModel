//! Vulkan 1.0, single frame in flight. CPU-visible writes are fenced, presentation
//! semaphores belong to individual swapchain images. All handles are private to
//! the activity thread and destroyed before releasing its native window.
use super::{bytes, Atlas, Driver, Frame, Instance, CAPACITY, UI_OFFSET};
use ash::{khr, prelude::VkResult, vk, Entry};
use std::{ffi::c_void, ptr, slice};

const UNIFORMS: u64 = 256;
const REAL: u32 = 0;
const TWO: u32 = 1;
const EDGE: u32 = 2;
const GROUND: u32 = 3;
const HUD: u32 = 4;
const DEPTH: u32 = 5;
const D16: vk::Format = vk::Format::D16_UNORM;
const COLOR: vk::Format = vk::Format::R8G8B8A8_UNORM;
const BAD: vk::Result = vk::Result::ERROR_INITIALIZATION_FAILED;
const DEPTH_READ: vk::ImageLayout = vk::ImageLayout::DEPTH_STENCIL_READ_ONLY_OPTIMAL;

struct Platform {
    _entry: Entry,
    instance: ash::Instance,
    surface_api: khr::surface::Instance,
    surface: vk::SurfaceKHR,
}
impl Drop for Platform {
    fn drop(&mut self) {
        unsafe {
            if self.surface != vk::SurfaceKHR::null() {
                self.surface_api.destroy_surface(self.surface, None)
            }
            self.instance.destroy_instance(None);
        }
    }
}
impl Platform {
    unsafe fn new(window: *mut c_void) -> VkResult<Self> {
        let entry = Entry::load().map_err(|_| BAD)?;
        let names = [
            khr::surface::NAME.as_ptr(),
            khr::android_surface::NAME.as_ptr(),
        ];
        let app = vk::ApplicationInfo::default()
            .application_name(c"VORIX Rust")
            .api_version(vk::API_VERSION_1_0);
        let info = vk::InstanceCreateInfo::default()
            .application_info(&app)
            .enabled_extension_names(if window.is_null() { &[] } else { &names });
        let instance = entry.create_instance(&info, None)?;
        let surface_api = khr::surface::Instance::new(&entry, &instance);
        let mut p = Self {
            _entry: entry,
            instance,
            surface_api,
            surface: vk::SurfaceKHR::null(),
        };
        if !window.is_null() {
            let android = khr::android_surface::Instance::new(&p._entry, &p.instance);
            p.surface = android.create_android_surface(
                &vk::AndroidSurfaceCreateInfoKHR::default().window(window.cast()),
                None,
            )?;
        }
        Ok(p)
    }
    unsafe fn select(&self) -> VkResult<(vk::PhysicalDevice, u32)> {
        for dev in self.instance.enumerate_physical_devices()? {
            let depth = self
                .instance
                .get_physical_device_format_properties(dev, D16);
            if !depth.optimal_tiling_features.contains(
                vk::FormatFeatureFlags::DEPTH_STENCIL_ATTACHMENT
                    | vk::FormatFeatureFlags::SAMPLED_IMAGE,
            ) {
                continue;
            }
            for (index, q) in self
                .instance
                .get_physical_device_queue_family_properties(dev)
                .iter()
                .enumerate()
            {
                if q.queue_flags.contains(vk::QueueFlags::GRAPHICS)
                    && (self.surface == vk::SurfaceKHR::null()
                        || self.surface_api.get_physical_device_surface_support(
                            dev,
                            index as u32,
                            self.surface,
                        )?)
                {
                    return Ok((dev, index as u32));
                }
            }
        }
        Err(BAD)
    }
}

#[derive(Default)]
struct Assets {
    memory: Vec<vk::DeviceMemory>,
    buffers: Vec<vk::Buffer>,
    images: Vec<vk::Image>,
    views: Vec<vk::ImageView>,
    samplers: Vec<vk::Sampler>,
    pipelines: Vec<vk::Pipeline>,
    modules: Vec<vk::ShaderModule>,
    passes: Vec<vk::RenderPass>,
    fb: Vec<vk::Framebuffer>,
    sets: vk::DescriptorPool,
    layout: vk::DescriptorSetLayout,
    set: vk::DescriptorSet,
    pipeline_layout: vk::PipelineLayout,
    pool: vk::CommandPool,
    command: vk::CommandBuffer,
    fence: vk::Fence,
    available: vk::Semaphore,
    presented: Vec<vk::Semaphore>,
    swapchain: vk::SwapchainKHR,
    geometry: vk::Buffer,
    geometry_memory: vk::DeviceMemory,
    capacity: usize,
    mapped: *mut u8,
    readback: vk::Buffer,
    output: *mut u8,
    depth_fb: vk::Framebuffer,
    targets: Vec<vk::Framebuffer>,
}
pub(super) struct Device {
    p: Platform,
    physical: vk::PhysicalDevice,
    gpu: ash::Device,
    queue: vk::Queue,
    swap: khr::swapchain::Device,
    size: vk::Extent2D,
    res: vk::Extent2D,
    a: Assets,
}
impl Drop for Device {
    fn drop(&mut self) {
        unsafe {
            let d = &self.gpu;
            let a = &self.a;
            let _ = d.device_wait_idle();
            d.destroy_command_pool(a.pool, None);
            d.destroy_fence(a.fence, None);
            d.destroy_semaphore(a.available, None);
            for &s in &a.presented {
                d.destroy_semaphore(s, None)
            }
            for &f in &a.fb {
                d.destroy_framebuffer(f, None)
            }
            for &handle in &a.pipelines {
                d.destroy_pipeline(handle, None)
            }
            for &m in &a.modules {
                d.destroy_shader_module(m, None)
            }
            for &pass in &a.passes {
                d.destroy_render_pass(pass, None)
            }
            d.destroy_pipeline_layout(a.pipeline_layout, None);
            d.destroy_descriptor_pool(a.sets, None);
            d.destroy_descriptor_set_layout(a.layout, None);
            for &s in &a.samplers {
                d.destroy_sampler(s, None)
            }
            for &v in &a.views {
                d.destroy_image_view(v, None)
            }
            for &i in &a.images {
                d.destroy_image(i, None)
            }
            for &b in &a.buffers {
                d.destroy_buffer(b, None)
            }
            for &m in &a.memory {
                d.free_memory(m, None)
            }
            if a.swapchain != vk::SwapchainKHR::null() {
                self.swap.destroy_swapchain(a.swapchain, None)
            }
            self.gpu.destroy_device(None);
        }
    }
}

fn range(aspect: vk::ImageAspectFlags) -> vk::ImageSubresourceRange {
    vk::ImageSubresourceRange::default()
        .aspect_mask(aspect)
        .level_count(1)
        .layer_count(1)
}
fn copy_region(size: vk::Extent2D) -> vk::BufferImageCopy {
    vk::BufferImageCopy::default()
        .image_subresource(
            vk::ImageSubresourceLayers::default()
                .aspect_mask(vk::ImageAspectFlags::COLOR)
                .layer_count(1),
        )
        .image_extent(vk::Extent3D {
            width: size.width,
            height: size.height,
            depth: 1,
        })
}

impl Device {
    pub(super) unsafe fn new(
        win: *mut c_void,
        w: i32,
        h: i32,
        res: u32,
        a: &Atlas,
    ) -> Result<Self, String> {
        Self::init(win, w, h, res, a).map_err(|err| format!("Vulkan init {err:?}"))
    }
    unsafe fn init(win: *mut c_void, w: i32, h: i32, res: u32, atlas: &Atlas) -> VkResult<Self> {
        let p = Platform::new(win)?;
        let (physical, family) = p.select()?;
        let q = [vk::DeviceQueueCreateInfo::default()
            .queue_family_index(family)
            .queue_priorities(&[1.])];
        let names = [khr::swapchain::NAME.as_ptr()];
        let info = vk::DeviceCreateInfo::default()
            .queue_create_infos(&q)
            .enabled_extension_names(if win.is_null() { &[] } else { &names });
        let gpu = p.instance.create_device(physical, &info, None)?;
        let queue = gpu.get_device_queue(family, 0);
        let swap = khr::swapchain::Device::new(&p.instance, &gpu);
        let mut dev = Self {
            p,
            physical,
            gpu,
            queue,
            swap,
            size: vk::Extent2D {
                width: w as u32,
                height: h as u32,
            },
            res: vk::Extent2D {
                width: res,
                height: res,
            },
            a: Assets::default(),
        };
        dev.setup(family, atlas)?;
        Ok(dev)
    }
    unsafe fn memory(
        &mut self,
        req: vk::MemoryRequirements,
        flags: vk::MemoryPropertyFlags,
    ) -> VkResult<vk::DeviceMemory> {
        let caps = self
            .p
            .instance
            .get_physical_device_memory_properties(self.physical);
        let ty = (0..caps.memory_type_count)
            .find(|&i| {
                req.memory_type_bits & (1 << i) != 0
                    && caps.memory_types[i as usize].property_flags.contains(flags)
            })
            .ok_or(BAD)?;
        let memory = self.gpu.allocate_memory(
            &vk::MemoryAllocateInfo::default()
                .memory_type_index(ty)
                .allocation_size(req.size),
            None,
        )?;
        self.a.memory.push(memory);
        Ok(memory)
    }
    unsafe fn buffer(
        &mut self,
        len: u64,
        usage: vk::BufferUsageFlags,
    ) -> VkResult<(vk::Buffer, *mut u8, vk::DeviceMemory)> {
        let buffer = self.gpu.create_buffer(
            &vk::BufferCreateInfo::default().size(len).usage(usage),
            None,
        )?;
        self.a.buffers.push(buffer);
        let memory = self.memory(
            self.gpu.get_buffer_memory_requirements(buffer),
            vk::MemoryPropertyFlags::HOST_VISIBLE | vk::MemoryPropertyFlags::HOST_COHERENT,
        )?;
        self.gpu.bind_buffer_memory(buffer, memory, 0)?;
        Ok((
            buffer,
            self.gpu
                .map_memory(memory, 0, len, vk::MemoryMapFlags::empty())?
                .cast(),
            memory,
        ))
    }
    unsafe fn image(
        &mut self,
        fmt: vk::Format,
        sz: vk::Extent2D,
        usage: vk::ImageUsageFlags,
    ) -> VkResult<vk::Image> {
        let info = vk::ImageCreateInfo::default()
            .image_type(vk::ImageType::TYPE_2D)
            .format(fmt)
            .extent(vk::Extent3D {
                width: sz.width,
                height: sz.height,
                depth: 1,
            })
            .mip_levels(1)
            .array_layers(1)
            .samples(vk::SampleCountFlags::TYPE_1)
            .tiling(vk::ImageTiling::OPTIMAL)
            .usage(usage);
        let image = self.gpu.create_image(&info, None)?;
        self.a.images.push(image);
        let memory = self.memory(
            self.gpu.get_image_memory_requirements(image),
            vk::MemoryPropertyFlags::DEVICE_LOCAL,
        )?;
        self.gpu.bind_image_memory(image, memory, 0)?;
        Ok(image)
    }
    unsafe fn view(&mut self, image: vk::Image, fmt: vk::Format) -> VkResult<vk::ImageView> {
        let aspect = if fmt == D16 {
            vk::ImageAspectFlags::DEPTH
        } else {
            vk::ImageAspectFlags::COLOR
        };
        let info = vk::ImageViewCreateInfo::default()
            .image(image)
            .view_type(vk::ImageViewType::TYPE_2D)
            .format(fmt)
            .subresource_range(range(aspect));
        let v = self.gpu.create_image_view(&info, None)?;
        self.a.views.push(v);
        Ok(v)
    }
    unsafe fn output(&mut self) -> VkResult<(vk::Format, Vec<vk::Image>)> {
        use vk::ImageUsageFlags as Uses;
        let surface = self.p.surface;
        if surface == vk::SurfaceKHR::null() {
            let img = self.image(
                COLOR,
                self.size,
                Uses::COLOR_ATTACHMENT | Uses::TRANSFER_SRC,
            )?;
            (self.a.readback, self.a.output, _) = self.buffer(
                self.size.width as u64 * self.size.height as u64 * 4,
                vk::BufferUsageFlags::TRANSFER_DST,
            )?;
            return Ok((COLOR, vec![img]));
        }
        let caps = self
            .p
            .surface_api
            .get_physical_device_surface_capabilities(self.physical, surface)?;
        let formats = self
            .p
            .surface_api
            .get_physical_device_surface_formats(self.physical, surface)?;
        let format = formats
            .into_iter()
            .find(|f| {
                matches!(f.format, COLOR | vk::Format::B8G8R8A8_UNORM)
                    && f.color_space == vk::ColorSpaceKHR::SRGB_NONLINEAR
            })
            .ok_or(BAD)?;
        // Android can report the display's natural orientation in current_extent.
        // With IDENTITY, use the window's logical dimensions and let the compositor
        // rotate the image. Keep the projection, touch positions and HUD in sync.
        let min = caps.min_image_extent;
        let max = caps.max_image_extent;
        if self.size.width < min.width
            || self.size.height < min.height
            || self.size.width > max.width
            || self.size.height > max.height
        {
            return Err(BAD);
        }
        if self.size.width == 0
            || self.size.height == 0
            || !caps
                .supported_transforms
                .contains(vk::SurfaceTransformFlagsKHR::IDENTITY)
        {
            return Err(BAD);
        }
        let mut count = caps.min_image_count + 1;
        if caps.max_image_count > 0 {
            count = count.min(caps.max_image_count)
        }
        let alpha = [
            vk::CompositeAlphaFlagsKHR::OPAQUE,
            vk::CompositeAlphaFlagsKHR::INHERIT,
        ]
        .into_iter()
        .find(|f| caps.supported_composite_alpha.contains(*f))
        .ok_or(BAD)?;
        let info = vk::SwapchainCreateInfoKHR::default()
            .surface(surface)
            .min_image_count(count)
            .image_format(format.format)
            .image_color_space(format.color_space)
            .image_extent(self.size)
            .image_array_layers(1)
            .image_usage(Uses::COLOR_ATTACHMENT)
            .pre_transform(vk::SurfaceTransformFlagsKHR::IDENTITY)
            .composite_alpha(alpha)
            .present_mode(vk::PresentModeKHR::FIFO)
            .clipped(true);
        self.a.swapchain = self.swap.create_swapchain(&info, None)?;
        let images = self.swap.get_swapchain_images(self.a.swapchain)?;
        self.a.available = self
            .gpu
            .create_semaphore(&vk::SemaphoreCreateInfo::default(), None)?;
        for _ in &images {
            self.a.presented.push(
                self.gpu
                    .create_semaphore(&vk::SemaphoreCreateInfo::default(), None)?,
            );
        }
        Ok((format.format, images))
    }
    unsafe fn pass(&mut self, color: Option<vk::Format>) -> VkResult<vk::RenderPass> {
        use vk::{AccessFlags as A, ImageLayout as Layout, PipelineStageFlags as S};
        let common = vk::AttachmentDescription::default()
            .samples(vk::SampleCountFlags::TYPE_1)
            .load_op(vk::AttachmentLoadOp::CLEAR)
            .store_op(vk::AttachmentStoreOp::STORE)
            .stencil_load_op(vk::AttachmentLoadOp::DONT_CARE)
            .stencil_store_op(vk::AttachmentStoreOp::DONT_CARE);
        let mut attachments = Vec::new();
        if let Some(fmt) = color {
            attachments.push(common.format(fmt).final_layout(
                if self.a.swapchain == vk::SwapchainKHR::null() {
                    Layout::TRANSFER_SRC_OPTIMAL
                } else {
                    Layout::PRESENT_SRC_KHR
                },
            ));
        }
        let depth = vk::AttachmentReference::default()
            .attachment(attachments.len() as u32)
            .layout(Layout::DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
        attachments.push(common.format(D16).final_layout(if color.is_some() {
            Layout::DEPTH_STENCIL_ATTACHMENT_OPTIMAL
        } else {
            DEPTH_READ
        }));
        let rgb = [vk::AttachmentReference::default()
            .attachment(0)
            .layout(Layout::COLOR_ATTACHMENT_OPTIMAL)];
        let sub = [vk::SubpassDescription::default()
            .pipeline_bind_point(vk::PipelineBindPoint::GRAPHICS)
            .color_attachments(if color.is_some() { &rgb } else { &[] })
            .depth_stencil_attachment(&depth)];
        let write_stages =
            S::LATE_FRAGMENT_TESTS | S::EARLY_FRAGMENT_TESTS | S::COLOR_ATTACHMENT_OUTPUT;
        let writes = A::DEPTH_STENCIL_ATTACHMENT_WRITE | A::COLOR_ATTACHMENT_WRITE;
        let deps = [
            vk::SubpassDependency::default()
                .src_subpass(vk::SUBPASS_EXTERNAL)
                .dst_subpass(0)
                .src_stage_mask(S::FRAGMENT_SHADER | write_stages)
                .dst_stage_mask(write_stages)
                .src_access_mask(A::SHADER_READ | writes)
                .dst_access_mask(writes | A::DEPTH_STENCIL_ATTACHMENT_READ),
            vk::SubpassDependency::default()
                .src_subpass(0)
                .dst_subpass(vk::SUBPASS_EXTERNAL)
                .src_stage_mask(write_stages)
                .dst_stage_mask(S::FRAGMENT_SHADER | S::TRANSFER)
                .src_access_mask(writes)
                .dst_access_mask(A::SHADER_READ | A::TRANSFER_READ),
        ];
        let pass = self.gpu.create_render_pass(
            &vk::RenderPassCreateInfo::default()
                .attachments(&attachments)
                .subpasses(&sub)
                .dependencies(&deps),
            None,
        )?;
        self.a.passes.push(pass);
        Ok(pass)
    }
    unsafe fn target(
        &mut self,
        pass: vk::RenderPass,
        views: &[vk::ImageView],
        size: vk::Extent2D,
    ) -> VkResult<vk::Framebuffer> {
        let fb = self.gpu.create_framebuffer(
            &vk::FramebufferCreateInfo::default()
                .render_pass(pass)
                .attachments(views)
                .width(size.width)
                .height(size.height)
                .layers(1),
            None,
        )?;
        self.a.fb.push(fb);
        Ok(fb)
    }
    unsafe fn texture(&mut self, atlas: &Atlas) -> VkResult<vk::ImageView> {
        use vk::{AccessFlags as A, ImageLayout as L, PipelineStageFlags as S};
        let len = atlas.pixels.len();
        if len > self.a.capacity {
            return Err(BAD);
        }
        ptr::copy_nonoverlapping(atlas.pixels.as_ptr(), self.a.mapped, len);
        let sz = vk::Extent2D {
            width: atlas.w as u32,
            height: atlas.h as u32,
        };
        let fmt = vk::Format::R8_UNORM;
        let img = self.image(
            fmt,
            sz,
            vk::ImageUsageFlags::TRANSFER_DST | vk::ImageUsageFlags::SAMPLED,
        )?;
        let cmd = self.a.command;
        let d = &self.gpu;
        d.begin_command_buffer(
            cmd,
            &vk::CommandBufferBeginInfo::default()
                .flags(vk::CommandBufferUsageFlags::ONE_TIME_SUBMIT),
        )?;
        let barrier = vk::ImageMemoryBarrier::default()
            .image(img)
            .subresource_range(range(vk::ImageAspectFlags::COLOR))
            .src_queue_family_index(vk::QUEUE_FAMILY_IGNORED)
            .dst_queue_family_index(vk::QUEUE_FAMILY_IGNORED);
        d.cmd_pipeline_barrier(
            cmd,
            S::TOP_OF_PIPE,
            S::TRANSFER,
            vk::DependencyFlags::empty(),
            &[],
            &[],
            &[barrier
                .new_layout(L::TRANSFER_DST_OPTIMAL)
                .dst_access_mask(A::TRANSFER_WRITE)],
        );
        d.cmd_copy_buffer_to_image(
            cmd,
            self.a.geometry,
            img,
            L::TRANSFER_DST_OPTIMAL,
            &[copy_region(sz)],
        );
        d.cmd_pipeline_barrier(
            cmd,
            S::TRANSFER,
            S::FRAGMENT_SHADER,
            vk::DependencyFlags::empty(),
            &[],
            &[],
            &[barrier
                .old_layout(L::TRANSFER_DST_OPTIMAL)
                .new_layout(L::SHADER_READ_ONLY_OPTIMAL)
                .src_access_mask(A::TRANSFER_WRITE)
                .dst_access_mask(A::SHADER_READ)],
        );
        d.end_command_buffer(cmd)?;
        d.queue_submit(
            self.queue,
            &[vk::SubmitInfo::default().command_buffers(&[cmd])],
            vk::Fence::null(),
        )?;
        d.queue_wait_idle(self.queue)?;
        self.view(img, fmt)
    }

    unsafe fn descriptors(&mut self, shadow: vk::ImageView, atlas: vk::ImageView) -> VkResult<()> {
        use vk::DescriptorType as T;
        let d = &self.gpu;
        let a = &mut self.a;
        let sampler = vk::SamplerCreateInfo::default()
            .address_mode_u(vk::SamplerAddressMode::CLAMP_TO_EDGE)
            .address_mode_v(vk::SamplerAddressMode::CLAMP_TO_EDGE)
            .address_mode_w(vk::SamplerAddressMode::CLAMP_TO_EDGE);
        a.samplers.push(d.create_sampler(&sampler, None)?);
        a.samplers.push(
            d.create_sampler(
                &sampler
                    .min_filter(vk::Filter::LINEAR)
                    .mag_filter(vk::Filter::LINEAR),
                None,
            )?,
        );
        let uniform = T::UNIFORM_BUFFER;
        let image = T::COMBINED_IMAGE_SAMPLER;
        let bindings = [0, 1, 2].map(|i| {
            vk::DescriptorSetLayoutBinding::default()
                .binding(i)
                .descriptor_count(1)
                .descriptor_type(if i == 0 { uniform } else { image })
                .stage_flags(if i == 0 {
                    vk::ShaderStageFlags::VERTEX | vk::ShaderStageFlags::FRAGMENT
                } else {
                    vk::ShaderStageFlags::FRAGMENT
                })
        });
        a.layout = d.create_descriptor_set_layout(
            &vk::DescriptorSetLayoutCreateInfo::default().bindings(&bindings),
            None,
        )?;
        let sizes = [
            vk::DescriptorPoolSize::default()
                .ty(uniform)
                .descriptor_count(1),
            vk::DescriptorPoolSize::default()
                .ty(image)
                .descriptor_count(2),
        ];
        a.sets = d.create_descriptor_pool(
            &vk::DescriptorPoolCreateInfo::default()
                .max_sets(1)
                .pool_sizes(&sizes),
            None,
        )?;
        a.set = d.allocate_descriptor_sets(
            &vk::DescriptorSetAllocateInfo::default()
                .descriptor_pool(a.sets)
                .set_layouts(&[a.layout]),
        )?[0];
        let buf = [vk::DescriptorBufferInfo::default()
            .buffer(a.geometry)
            .range(UNIFORMS)];
        let map = [vk::DescriptorImageInfo::default()
            .sampler(a.samplers[0])
            .image_view(shadow)
            .image_layout(DEPTH_READ)];
        let labels = [vk::DescriptorImageInfo::default()
            .sampler(a.samplers[1])
            .image_view(atlas)
            .image_layout(vk::ImageLayout::SHADER_READ_ONLY_OPTIMAL)];
        let write = vk::WriteDescriptorSet::default().dst_set(a.set);
        d.update_descriptor_sets(
            &[
                write
                    .dst_binding(0)
                    .descriptor_type(uniform)
                    .buffer_info(&buf),
                write.dst_binding(1).descriptor_type(image).image_info(&map),
                write
                    .dst_binding(2)
                    .descriptor_type(image)
                    .image_info(&labels),
            ],
            &[],
        );
        let push = vk::PushConstantRange::default()
            .stage_flags(vk::ShaderStageFlags::VERTEX)
            .size(80);
        a.pipeline_layout = d.create_pipeline_layout(
            &vk::PipelineLayoutCreateInfo::default()
                .set_layouts(&[a.layout])
                .push_constant_ranges(&[push]),
            None,
        )?;
        Ok(())
    }
    unsafe fn shader(&mut self, spv: &[u8]) -> VkResult<vk::ShaderModule> {
        let words = ash::util::read_spv(&mut std::io::Cursor::new(spv)).map_err(|_| BAD)?;
        let s = self
            .gpu
            .create_shader_module(&vk::ShaderModuleCreateInfo::default().code(&words), None)?;
        self.a.modules.push(s);
        Ok(s)
    }
    unsafe fn pipeline(&mut self, kind: u32, pair: [vk::ShaderModule; 2]) -> VkResult<()> {
        use vk::Format as F;
        let stage = vk::PipelineShaderStageCreateInfo::default().name(c"main");
        let stages = [
            stage.stage(vk::ShaderStageFlags::VERTEX).module(pair[0]),
            stage.stage(vk::ShaderStageFlags::FRAGMENT).module(pair[1]),
        ];
        let bindings = [
            vk::VertexInputBindingDescription::default().stride(if kind == HUD { 16 } else { 28 }),
        ];
        let attr = |location, format, offset| {
            vk::VertexInputAttributeDescription::default()
                .location(location)
                .format(format)
                .offset(offset)
        };
        let mesh = [
            attr(0, F::R32G32B32_SFLOAT, 0),
            attr(1, F::R32G32B32A32_SFLOAT, 12),
        ];
        let hud = [
            attr(0, F::R32G32_SFLOAT, 0),
            attr(1, F::R16G16_UNORM, 8),
            attr(2, F::R8G8B8A8_UNORM, 12),
        ];
        let input = vk::PipelineVertexInputStateCreateInfo::default()
            .vertex_binding_descriptions(if kind == GROUND { &[] } else { &bindings })
            .vertex_attribute_descriptions(match kind {
                GROUND => &[],
                HUD => &hud,
                DEPTH => &mesh[..1],
                _ => &mesh,
            });
        let assembly = vk::PipelineInputAssemblyStateCreateInfo::default()
            .topology(vk::PrimitiveTopology::TRIANGLE_LIST);
        let view = vk::PipelineViewportStateCreateInfo::default()
            .viewport_count(1)
            .scissor_count(1);
        let sample = vk::PipelineMultisampleStateCreateInfo::default()
            .rasterization_samples(vk::SampleCountFlags::TYPE_1);
        let raster = vk::PipelineRasterizationStateCreateInfo::default()
            .line_width(1.)
            .front_face(vk::FrontFace::COUNTER_CLOCKWISE)
            .cull_mode(match kind {
                REAL => vk::CullModeFlags::BACK,
                EDGE => vk::CullModeFlags::FRONT,
                _ => vk::CullModeFlags::NONE,
            });
        let z = kind != GROUND && kind != HUD;
        let depth = vk::PipelineDepthStencilStateCreateInfo::default()
            .depth_test_enable(z)
            .depth_write_enable(z)
            .depth_compare_op(vk::CompareOp::LESS);
        let rgba = [vk::PipelineColorBlendAttachmentState::default()
            .color_write_mask(vk::ColorComponentFlags::RGBA)
            .blend_enable(kind == HUD)
            .src_color_blend_factor(vk::BlendFactor::SRC_ALPHA)
            .dst_color_blend_factor(vk::BlendFactor::ONE_MINUS_SRC_ALPHA)
            .src_alpha_blend_factor(vk::BlendFactor::ONE)
            .dst_alpha_blend_factor(vk::BlendFactor::ONE_MINUS_SRC_ALPHA)];
        let blend = vk::PipelineColorBlendStateCreateInfo::default()
            .attachments(if kind == DEPTH { &[] } else { &rgba });
        let dynamic = vk::PipelineDynamicStateCreateInfo::default()
            .dynamic_states(&[vk::DynamicState::VIEWPORT, vk::DynamicState::SCISSOR]);
        let info = vk::GraphicsPipelineCreateInfo::default()
            .stages(&stages)
            .vertex_input_state(&input)
            .input_assembly_state(&assembly)
            .viewport_state(&view)
            .multisample_state(&sample)
            .rasterization_state(&raster)
            .depth_stencil_state(&depth)
            .color_blend_state(&blend)
            .dynamic_state(&dynamic)
            .layout(self.a.pipeline_layout)
            .render_pass(self.a.passes[usize::from(kind != DEPTH)]);
        match self
            .gpu
            .create_graphics_pipelines(vk::PipelineCache::null(), &[info], None)
        {
            Ok(p) => self.a.pipelines.extend(p),
            Err((p, e)) => {
                self.a.pipelines.extend(p);
                return Err(e);
            }
        }
        Ok(())
    }
    unsafe fn setup(&mut self, family: u32, atlas: &Atlas) -> VkResult<()> {
        use vk::{BufferUsageFlags as B, ImageUsageFlags as I};
        self.a.pool = self.gpu.create_command_pool(
            &vk::CommandPoolCreateInfo::default()
                .queue_family_index(family)
                .flags(vk::CommandPoolCreateFlags::RESET_COMMAND_BUFFER),
            None,
        )?;
        self.a.command = self.gpu.allocate_command_buffers(
            &vk::CommandBufferAllocateInfo::default()
                .command_pool(self.a.pool)
                .command_buffer_count(1),
        )?[0];
        self.a.fence = self.gpu.create_fence(
            &vk::FenceCreateInfo::default().flags(vk::FenceCreateFlags::SIGNALED),
            None,
        )?;
        // This buffer stages the UI atlas once before it holds geometry.
        // The expanded alpha texture can exceed the initial mesh budget.
        self.a.capacity = CAPACITY.max(atlas.pixels.len());
        (self.a.geometry, self.a.mapped, self.a.geometry_memory) = self.buffer(
            self.a.capacity as u64 + UNIFORMS,
            B::VERTEX_BUFFER | B::INDEX_BUFFER | B::UNIFORM_BUFFER | B::TRANSFER_SRC,
        )?;
        let (format, outputs) = self.output()?;
        let shadow = self.image(D16, self.res, I::DEPTH_STENCIL_ATTACHMENT | I::SAMPLED)?;
        let shadow_view = self.view(shadow, D16)?;
        let z = self.image(D16, self.size, I::DEPTH_STENCIL_ATTACHMENT)?;
        let zview = self.view(z, D16)?;
        let depth_pass = self.pass(None)?;
        let main_pass = self.pass(Some(format))?;
        self.a.depth_fb = self.target(depth_pass, &[shadow_view], self.res)?;
        for img in outputs {
            let view = self.view(img, format)?;
            let target = self.target(main_pass, &[view, zview], self.size)?;
            self.a.targets.push(target);
        }
        let labels = self.texture(atlas)?;
        self.descriptors(shadow_view, labels)?;
        macro_rules! shaders {
            ($name:literal) => {
                [
                    self.shader(include_bytes!(concat!(
                        "../../assets/spirv/",
                        $name,
                        ".vert.spv"
                    )))?,
                    self.shader(include_bytes!(concat!(
                        "../../assets/spirv/",
                        $name,
                        ".frag.spv"
                    )))?,
                ]
            };
        }
        let mesh = shaders!("mesh");
        let ground = shaders!("ground");
        let hud = shaders!("hud");
        let depth = shaders!("depth");
        for (i, pair) in [mesh, mesh, mesh, ground, hud, depth]
            .into_iter()
            .enumerate()
        {
            self.pipeline(i as u32, pair)?;
        }
        for m in self.a.modules.drain(..) {
            self.gpu.destroy_shader_module(m, None)
        }
        Ok(())
    }
    unsafe fn use_pipeline(&self, kind: u32) {
        self.gpu.cmd_bind_pipeline(
            self.a.command,
            vk::PipelineBindPoint::GRAPHICS,
            self.a.pipelines[kind as usize],
        );
    }
    unsafe fn objects(&self, f: &Frame, depth: bool) {
        let cmd = self.a.command;
        let mut last = None;
        let mut bound = None;
        for obj in &f.draws {
            if !depth && !obj.visible {
                continue;
            }
            if bound != Some(obj.vertex_offset) {
                let base = UNIFORMS + obj.vertex_offset as u64;
                self.gpu
                    .cmd_bind_vertex_buffers(cmd, 0, &[self.a.geometry], &[base]);
                self.gpu.cmd_bind_index_buffer(
                    cmd,
                    self.a.geometry,
                    UNIFORMS + obj.index_offset as u64,
                    vk::IndexType::UINT16,
                );
                bound = Some(obj.vertex_offset);
            }
            let mut draw = |kind: u32, object: &Instance| {
                if last != Some(kind) {
                    self.use_pipeline(kind);
                    last = Some(kind)
                }
                self.gpu.cmd_push_constants(
                    cmd,
                    self.a.pipeline_layout,
                    vk::ShaderStageFlags::VERTEX,
                    0,
                    bytes(slice::from_ref(object)),
                );
                self.gpu.cmd_draw_indexed(cmd, obj.count, 1, 0, 0, 0);
            };
            if !depth {
                if let Some(outline) = &obj.outline {
                    draw(EDGE, outline)
                }
            }
            draw(
                if depth {
                    DEPTH
                } else if obj.solid {
                    REAL
                } else {
                    TWO
                },
                &obj.data,
            );
        }
    }
    unsafe fn viewport(&self, area: [i32; 4]) {
        let [x, y, w, h] = area;
        let vp = vk::Viewport::default()
            .x(x as f32)
            .y(y as f32)
            .width(w as f32)
            .height(h as f32)
            .max_depth(1.);
        self.gpu.cmd_set_viewport(self.a.command, 0, &[vp]);
        self.gpu.cmd_set_scissor(
            self.a.command,
            0,
            &[vk::Rect2D {
                offset: vk::Offset2D { x, y },
                extent: vk::Extent2D {
                    width: w as u32,
                    height: h as u32,
                },
            }],
        );
    }
    unsafe fn submit(&self, f: &Frame) -> VkResult<()> {
        let d = &self.gpu;
        let a = &self.a;
        let live = a.swapchain != vk::SwapchainKHR::null();
        let image = if live {
            self.swap
                .acquire_next_image(a.swapchain, 500_000_000, a.available, vk::Fence::null())?
                .0
        } else {
            0
        };
        ptr::copy_nonoverlapping(bytes(slice::from_ref(&f.view)).as_ptr(), a.mapped, 256);
        let cmd = a.command;
        d.reset_command_buffer(cmd, vk::CommandBufferResetFlags::empty())?;
        d.begin_command_buffer(
            cmd,
            &vk::CommandBufferBeginInfo::default()
                .flags(vk::CommandBufferUsageFlags::ONE_TIME_SUBMIT),
        )?;
        let depth = vk::ClearValue {
            depth_stencil: vk::ClearDepthStencilValue {
                depth: 1.,
                stencil: 0,
            },
        };
        let color = vk::ClearValue {
            color: vk::ClearColorValue {
                float32: [0.05, 0.08, 0.12, 1.],
            },
        };
        d.cmd_bind_descriptor_sets(
            cmd,
            vk::PipelineBindPoint::GRAPHICS,
            a.pipeline_layout,
            0,
            &[a.set],
            &[],
        );
        if f.refresh {
            d.cmd_begin_render_pass(
                cmd,
                &vk::RenderPassBeginInfo::default()
                    .framebuffer(a.depth_fb)
                    .render_pass(a.passes[0])
                    .render_area(vk::Rect2D::default().extent(self.res))
                    .clear_values(&[depth]),
                vk::SubpassContents::INLINE,
            );
            self.viewport([0, 0, self.res.width as i32, self.res.height as i32]);
            if f.shadows {
                self.objects(f, true)
            }
            d.cmd_end_render_pass(cmd);
        }
        d.cmd_begin_render_pass(
            cmd,
            &vk::RenderPassBeginInfo::default()
                .framebuffer(a.targets[image as usize])
                .render_pass(a.passes[1])
                .render_area(vk::Rect2D::default().extent(self.size))
                .clear_values(&[color, depth]),
            vk::SubpassContents::INLINE,
        );
        self.viewport(f.area);
        self.use_pipeline(GROUND);
        d.cmd_draw(cmd, 3, 1, 0, 0);
        self.objects(f, false);
        self.use_pipeline(HUD);
        d.cmd_bind_vertex_buffers(cmd, 0, &[a.geometry], &[UNIFORMS + UI_OFFSET as u64]);
        d.cmd_draw(cmd, f.count, 1, 0, 0);
        d.cmd_end_render_pass(cmd);
        if !live {
            d.cmd_copy_image_to_buffer(
                cmd,
                a.images[0],
                vk::ImageLayout::TRANSFER_SRC_OPTIMAL,
                a.readback,
                &[copy_region(self.size)],
            );
            let barrier = vk::MemoryBarrier::default()
                .src_access_mask(vk::AccessFlags::TRANSFER_WRITE)
                .dst_access_mask(vk::AccessFlags::HOST_READ);
            d.cmd_pipeline_barrier(
                cmd,
                vk::PipelineStageFlags::TRANSFER,
                vk::PipelineStageFlags::HOST,
                vk::DependencyFlags::empty(),
                &[barrier],
                &[],
                &[],
            );
        }
        d.end_command_buffer(cmd)?;
        d.reset_fences(&[a.fence])?;
        let available = [a.available];
        let signal = if live {
            &a.presented[image as usize..=image as usize]
        } else {
            &[]
        };
        let commands = [cmd];
        let mut submit = vk::SubmitInfo::default().command_buffers(&commands);
        if live {
            submit = submit
                .wait_semaphores(&available)
                .wait_dst_stage_mask(&[vk::PipelineStageFlags::COLOR_ATTACHMENT_OUTPUT])
                .signal_semaphores(signal);
        }
        d.queue_submit(self.queue, &[submit], a.fence)?;
        if live {
            self.swap.queue_present(
                self.queue,
                &vk::PresentInfoKHR::default()
                    .wait_semaphores(signal)
                    .swapchains(&[a.swapchain])
                    .image_indices(&[image]),
            )?;
        }
        Ok(())
    }
}
impl Driver for Device {
    fn begin(&mut self) -> Result<(i32, i32), String> {
        unsafe {
            self.gpu
                .wait_for_fences(&[self.a.fence], true, 1_000_000_000)
        }
        .map_err(|e| format!("Vulkan wait {e:?}"))?;
        Ok((self.size.width as i32, self.size.height as i32))
    }
    fn resize(&mut self, bytes: usize) -> Result<(), String> {
        // begin() already waited for the single in-flight frame. Allocate the
        // replacement before retiring the descriptor and backing allocation.
        use vk::BufferUsageFlags as B;
        unsafe {
            let (geometry, mapped, memory) = self
                .buffer(
                    UNIFORMS + bytes as u64,
                    B::VERTEX_BUFFER | B::INDEX_BUFFER | B::UNIFORM_BUFFER,
                )
                .map_err(|e| format!("Vulkan buffer {e:?}"))?;
            let a = &mut self.a;
            let info = [vk::DescriptorBufferInfo::default()
                .buffer(geometry)
                .range(UNIFORMS)];
            let binding = vk::WriteDescriptorSet::default()
                .dst_set(a.set)
                .dst_binding(0)
                .descriptor_type(vk::DescriptorType::UNIFORM_BUFFER)
                .buffer_info(&info);
            self.gpu.update_descriptor_sets(&[binding], &[]);
            self.gpu.unmap_memory(a.geometry_memory);
            self.gpu.destroy_buffer(a.geometry, None);
            self.gpu.free_memory(a.geometry_memory, None);
            a.buffers.retain(|&b| b != a.geometry);
            a.memory.retain(|&m| m != a.geometry_memory);
            a.geometry = geometry;
            a.mapped = mapped;
            a.geometry_memory = memory;
            a.capacity = bytes;
        }
        Ok(())
    }
    fn write(&mut self, offset: usize, data: &[u8]) {
        assert!(offset <= self.a.capacity && data.len() <= self.a.capacity - offset);
        unsafe {
            ptr::copy_nonoverlapping(
                data.as_ptr(),
                self.a.mapped.add(UNIFORMS as usize + offset),
                data.len(),
            );
        }
    }
    fn render(&mut self, f: &Frame) -> Result<(), String> {
        unsafe { self.submit(f) }.map_err(|e| format!("Vulkan frame {e:?}"))
    }
    #[cfg(not(target_os = "android"))]
    fn pixels(&mut self) -> Result<Vec<u8>, String> {
        let (w, h) = self.begin()?;
        if self.a.output.is_null() {
            return Err("only offscreen targets can be read".into());
        }
        Ok(unsafe { slice::from_raw_parts(self.a.output, w as usize * h as usize * 4).to_vec() })
    }
}
