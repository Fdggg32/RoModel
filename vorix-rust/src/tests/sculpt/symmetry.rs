use super::*;

fn set_axes(e: &mut Editor, axes: u8) {
    for i in 0..3 {
        if axes & (1 << i) != 0 {
            e.act(ToggleSymmetry(i));
        }
    }
    assert_eq!(e.brushes.axes, axes);
}

#[test]
fn local_reflections_match_the_original_brush_after_rotation_and_scaling() {
    let original = &Shape::Sphere.geometry().points;
    for b in Brush::ALL {
        let mut e = sphere(&format!("local-{b:?}"));
        let pose = &mut e.scene.nodes[0].pose;
        pose.rot = Vec3::new(0.11, -0.22, 0.37);
        pose.scale = Vec3::new(1.2, 0.91, 1.08);
        set_axes(&mut e, 7);
        e.act(ChooseBrush(b));
        e.brushes.adjust(Control::Radius, 35);
        let start = MID + vec2(37., 22.);
        swipe(&mut e, start, start + vec2(7., -9.), 3);
        assert_eq!(e.undo.len(), 1, "{b:?}");
        let result = mesh(&e).points.clone();
        let mut moved = 0;
        for (i, &v) in original.iter().enumerate() {
            let delta = result[i] - v;
            if delta.length() < 1e-6 {
                continue;
            }
            moved += 1;
            for axis in 0..3 {
                let mut sign = Vec3::ONE;
                sign[axis] = -1.;
                let j = original
                    .iter()
                    .position(|p| (*p - v * sign).length() < 1e-5)
                    .unwrap();
                let error = (result[j] - original[j] - delta * sign).length();
                assert!(error < 2e-6, "{b:?} {axis} {v:?} diff {error}");
            }
        }
        assert!(moved >= 8);
        e.act(Undo);
        assert_eq!(&mesh(&e).points, original);
        e.act(Redo);
        assert_eq!(mesh(&e).points, result);
    }
}

#[test]
fn center_does_not_double_stamp_and_a_mirrored_grab_can_return_to_origin() {
    let mut a = sphere("seam-before");
    let mut b = sphere("seam-after");
    set_axes(&mut b, 1);
    let start = MID + Vec2::Y * 3.;
    tap(&mut a, start);
    tap(&mut b, start);
    let i = Shape::Sphere
        .geometry()
        .points
        .iter()
        .position(|p| p.z > 0.5999)
        .unwrap();
    assert!((mesh(&b).points[i].z - mesh(&a).points[i].z).abs() < 1e-6);
    assert!(mesh(&b).points[i].x.abs() < 1e-6);
    b.act(ChooseBrush(Brush::Grab));
    let before = mesh(&b).points.clone();
    b.start(start, SIZE, None);
    b.motion(start + vec2(12., 9.), SIZE);
    assert_ne!(mesh(&b).points, before);
    assert_eq!(mesh(&b).points[i].x, before[i].x);
    b.motion(start, SIZE);
    b.end(start, SIZE, None);
    assert_eq!(mesh(&b).points, before);
}

#[test]
fn masks_protect_all_tools_without_recording_invisible_edits() {
    let mut e = sphere("mask-tools");
    e.act(InvertMask);
    let full = encode(&e.scene).unwrap();
    set_axes(&mut e, 3);
    for b in Brush::ALL {
        e.act(ChooseBrush(b));
        swipe(&mut e, MID, MID + vec2(35., 8.), 4);
        assert_eq!(encode(&e.scene).unwrap(), full, "{b:?}");
        assert_eq!(e.undo.len(), 1);
    }
    e.act(ClearMask);
    e.act(Undo);
    assert_eq!(encode(&e.scene).unwrap(), full);
    e.act(Redo);
    assert!(e.scene.nodes[0].mask.is_none());
    e.act(Undo);
    e.act(Undo);
    e.act(ClearMask);
    e.act(ChooseBrush(Brush::Mask));
    e.act(Pull);
    tap(&mut e, MID);
    assert_eq!(e.redo.len(), 2);
}

#[test]
fn partial_protection_at_the_destination_scales_displacement() {
    let mut e = sphere("mask-destination");
    let pos = MID + vec2(48., -3.);
    e.act(ChooseBrush(Brush::Mask));
    e.brushes.adjust(Control::Radius, 38);
    e.brushes.adjust(Control::Softness, 0);
    e.brushes.adjust(Control::Strength, 50);
    tap(&mut e, pos);
    let mask = e.scene.nodes[0].mask.clone().unwrap();
    assert!(mask.contains(&128));
    e.act(ChooseBrush(Brush::Draw));
    set_axes(&mut e, 1);
    let base = mesh(&e).points.clone();
    tap(&mut e, MID - vec2(48., 3.));
    let mut pairs = 0;
    for (i, &w) in mask.iter().enumerate() {
        let d = mesh(&e).points[i].distance(base[i]);
        if w == 0 || d < 1e-5 {
            continue;
        }
        let j = base
            .iter()
            .position(|p| (*p - base[i] * Vec3::new(-1., 1., 1.)).length() < 1e-5)
            .unwrap();
        assert_eq!(mask[j], 0);
        let other = mesh(&e).points[j].distance(base[j]);
        assert!((d - other * 127. / 255.).abs() < 1e-6);
        pairs += 1;
    }
    assert!(pairs > 2);
}

#[test]
fn mirrored_paint_erase_invert_copy_and_project_round_trip() {
    let case = "mask-files";
    let mut e = sphere(case);
    set_axes(&mut e, 5);
    e.act(ChooseBrush(Brush::Mask));
    let original = e.scene.obj();
    let start = MID + vec2(42., 12.);
    swipe(&mut e, start, start + vec2(3., -28.), 9);
    assert_eq!(e.undo.len(), 1);
    assert!(e.scene.nodes[0].sculpt.is_none());
    assert_eq!(e.scene.obj(), original);
    let paint = e.scene.nodes[0].mask.clone().unwrap();
    let mut sides = [false; 4];
    for (&w, p) in paint.iter().zip(&mesh(&e).points) {
        if w == 255 {
            sides[usize::from(p.x > 0.) + 2 * usize::from(p.z > 0.)] = true;
        }
    }
    assert_eq!(sides, [true; 4]);
    assert!(paint.iter().any(|v| (1..255).contains(v)));
    e.act(InvertMask);
    for (a, b) in paint
        .iter()
        .zip(e.scene.nodes[0].mask.as_ref().unwrap().iter())
    {
        assert_eq!(255 - a, *b);
    }
    e.act(Undo);
    e.act(Pull);
    tap(&mut e, start);
    let erased = e.scene.nodes[0].mask.as_ref().unwrap();
    assert!(erased
        .iter()
        .zip(paint.iter())
        .any(|(a, b)| *a == 0 && *b == 255));
    e.act(Undo);
    e.act(Copy);
    e.act(Use(Tool::Sculpt));
    e.act(ClearMask);
    assert!(e.scene.nodes[1].mask.is_none());
    assert_eq!(e.scene.nodes[0].mask.as_ref(), Some(&paint));
    assert!(e.flush(true));
    let resumed = Editor::new(project_dir(case));
    assert_eq!(resumed.scene.nodes[0].mask.as_ref(), Some(&paint));
    assert_eq!(resumed.brushes, e.brushes);
    assert_eq!(resumed.brushes.axes, 5);
    assert_eq!(resumed.brushes.active, Brush::Mask);
    let mut doc: serde_json::Value = serde_json::from_slice(&encode(&e.scene).unwrap()).unwrap();
    assert_eq!(doc["version"], 3);
    doc["version"] = 2.into();
    assert!(decode(&serde_json::to_vec(&doc).unwrap()).is_err());
    doc["version"] = 3.into();
    doc["scene"]["nodes"][0]["mask"] = serde_json::json!([255, 1]);
    assert!(decode(&serde_json::to_vec(&doc).unwrap()).is_err());
}

#[test]
fn welded_model_mask_maps_to_every_corner_and_topology_edit_can_be_undone() {
    let mut e = editor("weld-mask");
    e.scene.nodes.truncate(1);
    e.act(ToggleEdit);
    for _ in 0..2 {
        e.act(Model(Operation::Split));
    }
    e.act(ToggleEdit);
    e.act(Focus);
    e.act(Use(Tool::Sculpt));
    e.act(ChooseBrush(Brush::Mask));
    set_axes(&mut e, 1);
    tap(&mut e, MID);
    let mask = e.mask_overlay(0).unwrap().clone();
    let mut rendered = Vec::new();
    mesh(&e).render_mask(&mask, &mut rendered);
    assert_eq!(rendered.len(), mesh(&e).points.len());
    assert!(rendered.len() > mask.len());
    let saved = decode(&encode(&e.scene).unwrap()).unwrap();
    assert_eq!(saved.nodes[0].mask.as_ref(), Some(&mask));
    e.act(Use(Tool::Orbit));
    assert!(e.mask_overlay(0).is_none());
    e.act(ToggleEdit);
    e.act(Model(Operation::Split));
    assert!(e.scene.nodes[0].mask.is_none());
    e.act(Undo);
    assert_eq!(e.scene.nodes[0].mask.as_ref(), Some(&mask));
    assert_eq!(e.scene.obj(), saved.obj());
}

#[test]
fn v1_brush_preferences_migrate_without_enabling_symmetry() {
    let mut brushes = Brushes::default();
    brushes.active = Brush::Pinch;
    brushes.adjust(Control::Radius, 91);
    let mut old = brushes.encode()[..26].to_vec();
    old[0] = 1;
    assert_eq!(Brushes::decode(&old), brushes);
    old[1] = 8;
    assert_eq!(Brushes::decode(&old), Brushes::default());
}
