import * as p from "./vendor/pdf-lib.mjs";
import "./vendor/fontkit.js";

const key = p.PDFName.of;
const fieldLimit = 200;
export const sizeLimit = 20 * 1024 * 1024;
const resultLimit = 30 * 1024 * 1024;

export async function openFormPdf(bytes) {
    if (!bytes?.byteLength || bytes.byteLength > sizeLimit) throw new Error("Choose a PDF of 20 MiB or less.");
    let pdf;
    try { pdf = await p.PDFDocument.load(bytes, { updateMetadata: false }); }
    catch (error) {
        if (error instanceof p.EncryptedPDFError) throw new Error("Unlock the PDF before editing forms.");
        throw new Error("Could not open this PDF.");
    }
    const raw = pdf.catalog.lookupMaybe(key("AcroForm"), p.PDFDict);
    if (raw?.has(key("XFA"))) throw new Error("Dynamic XFA forms are unsupported. Use a standard AcroForm PDF.");
    const perms = pdf.catalog.lookupMaybe(key("Perms"), p.PDFDict);
    if (perms?.has(key("DocMDP")) ||
        raw && p.PDFAcroForm.fromDict(raw).getAllFields().some(([field]) => {
            if (field.FT?.()?.asString() !== "/Sig") return false;
            const value = field.dict.lookup(key("V"));
            return value !== undefined && value !== p.PDFNull;
        })) throw new Error("This PDF is already signed or certified. Choose an unsigned copy before editing forms.");
    if (pdf.getPageCount() < 1) throw new Error("The PDF has no pages.");
    return pdf;
}

function choicePairs(field) {
    return field.acroField.getOptions().map(({ value, display }) => [value.decodeText(), (display ?? value).decodeText()]);
}

function formModels(form) {
    const fields = form.getFields();
    if (fields.length > fieldLimit || fields.reduce((count, field) => count + field.acroField.getWidgets().length, 0) > 600) {
        throw new Error("This PDF has too many form fields or widgets.");
    }
    const seen = new Set();
    return fields.map(field => {
        const name = field.getName();
        if (!name || name.length > 250 || /[\u0000-\u001f]/.test(name) || seen.has(name))
            throw new Error("A field has an invalid or duplicate name.");
        seen.add(name);
        const alternate = field.acroField.dict.lookup(key("TU"));
        const label = alternate?.decodeText?.().trim().slice(0, 100) || name;
        let kind = "Unsupported", value = "", options = [], labels = [], multiline = false, max = 4000;
        if (field instanceof p.PDFTextField && !field.isPassword() && !field.isFileSelector() && !field.isRichFormatted()) {
            kind = "Text";
            value = field.getText() ?? "";
            multiline = field.isMultiline();
            const length = field.getMaxLength();
            if (length > 0) max = Math.min(length, max);
        } else if (field instanceof p.PDFCheckBox &&
            new Set(field.acroField.getWidgets().map(widget => widget.getOnValue()?.asString()).filter(Boolean)).size === 1 &&
            field.acroField.getWidgets().every(widget => Boolean(widget.getOnValue()))) {
            kind = "Check";
            value = String(field.isChecked());
        } else if (field instanceof p.PDFRadioGroup) {
            kind = "Radio";
            value = field.getSelected() ?? "";
            options = field.getOptions();
        } else if (field instanceof p.PDFDropdown && !field.isEditable() && !field.isMultiselect()) {
            kind = "Dropdown";
            const pairs = choicePairs(field);
            options = pairs.map(pair => pair[0]);
            labels = pairs.map(pair => pair[1]);
            value = field.getSelected()[0] ?? "";
        } else if (field instanceof p.PDFSignature) {
            if (field.acroField.dict.has(key("V")) && field.acroField.dict.lookup(key("V")) !== p.PDFNull) {
                throw new Error("This PDF is already signed. Choose an unsigned copy before editing forms.");
            }
            kind = "Signature";
        }
        if (options.length > 100 || options.concat(labels).some(o => o.length > 250) || value.length > 4000) {
            kind = "Unsupported";
            options = labels = [];
            value = "";
        }
        return { name, label, kind, value, options, labels, multiline, max,
            readOnly: field.isReadOnly(), required: field.isRequired(), exportable: field.isExported() };
    });
}

export async function inspectFormPdf(bytes) {
    const document = await openFormPdf(bytes);
    return { pages: document.getPageCount(), fields: formModels(document.getForm()) };
}

function widgetPlacement(page, rect) {
    const box = page.getCropBox();
    const angle = ((page.getRotation().angle % 360) + 360) % 360;
    if (angle % 90 || box.width <= 0 || box.height <= 0) throw new Error("The page has unsupported geometry.");
    const [l, t, dw, dh] = rect.map(value => value / 100);
    const r = l + dw;
    const b = t + dh;
    const swap = angle === 90 || angle === 270;
    const width = (swap ? box.height : box.width) * dw;
    const height = (swap ? box.width : box.height) * dh;
    const [x, y] = angle === 90 ? [box.x + b * box.width, box.y + l * box.height]
        : angle === 180 ? [box.x + (1 - l) * box.width, box.y + b * box.height]
        : angle === 270 ? [box.x + (1 - b) * box.width, box.y + (1 - l) * box.height]
        : [box.x + l * box.width, box.y + (1 - b) * box.height];
    return { x, y, width, height, angle, rectangle: p.rotateRectangle({ x, y, width, height }, 0, angle) };
}

function addSignature(doc, form, page, spec, rect) {
    const context = doc.context;
    const dict = context.obj({
        FT: "Sig", T: p.PDFHexString.fromText(spec.name), TU: p.PDFHexString.fromText(spec.label),
        Ff: spec.required ? 2 : 0, Kids: [],
    });
    const ref = context.register(dict);
    const field = p.PDFAcroSignature.fromDict(dict, ref);
    form.acroForm.addField(ref);
    const widget = p.PDFWidgetAnnotation.create(context, ref);
    widget.setRectangle(rect);
    widget.setP(page.ref);
    widget.setFlagTo(p.AnnotationFlags.Print, true);
    const { width, height } = rect;
    const inset = Math.min(.75, width / 4, height / 4);
    const n = value => p.numberToString(value);
    const body = "q .93 .96 .99 rg 0 0 " + n(width) + " " + n(height) +
        " re f .25 .41 .54 RG " + n(inset) + " w " + n(inset) + " " + n(inset) + " " +
        n(width - 2 * inset) + " " + n(height - 2 * inset) + " re S Q";
    const appearance = context.flateStream(body, {
        Type: "XObject", Subtype: "Form", BBox: [0, 0, width, height], Resources: {},
    });
    widget.setNormalAppearance(context.register(appearance));
    const widgetRef = context.register(widget.dict);
    field.addWidget(widgetRef);
    page.node.addAnnot(widgetRef);
}

function appearanceRef(field, widget) {
    const normal = widget.AP()?.get(key("N"));
    const context = widget.dict.context;
    const states = context.lookup(normal);
    if (states instanceof p.PDFStream) return normal instanceof p.PDFRef ? normal : context.register(states);
    if (states instanceof p.PDFDict) {
        const value = widget.getAppearanceState() ?? key("Off");
        const ref = states.get(value) ?? states.get(key("Off"));
        const stream = context.lookup(ref);
        if (stream instanceof p.PDFStream) return ref instanceof p.PDFRef ? ref : context.register(stream);
    }
    if (field instanceof p.PDFSignature) return undefined;
    throw new Error("“" + field.getName() + "” has no usable appearance to flatten.");
}

function appear(doc, page, ref, rect) {
    const stream = doc.context.lookup(ref);
    const values = (name, fallback) => {
        const array = stream?.dict?.lookupMaybe(key(name), p.PDFArray);
        return array ? array.asArray().map(number => doc.context.lookup(number, p.PDFNumber).asNumber()) : fallback;
    };
    const box = values("BBox");
    const matrix = values("Matrix", [1, 0, 0, 1, 0, 0]);
    if (box?.length !== 4 || matrix.length !== 6) throw new Error("A widget has unsupported appearance geometry.");
    const [a, b, c, d, e, f] = matrix;
    const corners = [box[0], box[2]].flatMap(x => [box[1], box[3]].map(y => [a * x + c * y + e, b * x + d * y + f]));
    const x = Math.min(...corners.map(point => point[0]));
    const y = Math.min(...corners.map(point => point[1]));
    const w = Math.max(...corners.map(point => point[0])) - x;
    const h = Math.max(...corners.map(point => point[1])) - y;
    if (!(w > 0 && h > 0)) throw new Error("A widget has unsupported appearance geometry.");
    const sx = rect.width / w;
    const sy = rect.height / h;
    const name = page.node.newXObject("FlatWidget", ref);
    page.pushOperators(p.pushGraphicsState(),
        p.concatTransformationMatrix(sx, 0, 0, sy, rect.x - x * sx, rect.y - y * sy),
        p.drawObject(name), p.popGraphicsState());
}

function flattenForms(doc, form) {
    const seen = new Set();
    for (const field of form.getFields()) for (const widget of field.acroField.getWidgets()) {
        seen.add(widget.dict);
        if (widget.hasFlag(p.AnnotationFlags.Hidden) || widget.hasFlag(p.AnnotationFlags.Invisible) ||
            widget.hasFlag(p.AnnotationFlags.NoView)) continue;
        const rect = widget.getRectangle();
        if (!(rect.width > 0 && rect.height > 0)) continue;
        const ref = appearanceRef(field, widget);
        if (ref) appear(doc, form.findWidgetPage(widget), ref, rect);
    }
    for (const page of doc.getPages()) {
        const annots = page.node.Annots();
        if (!annots) continue;
        for (let i = annots.size() - 1; i >= 0; i--) {
            const annotation = annots.lookup(i);
            if (annotation instanceof p.PDFDict && annotation.get(key("Subtype"))?.asString() === "/Widget") {
                if (!seen.has(annotation)) throw new Error("An unattached form widget cannot be flattened safely.");
                annots.remove(i);
            }
        }
    }
    doc.catalog.delete(key("AcroForm"));
}

export async function applyFormPlan(input, plan, fontBytes) {
    const doc = await openFormPdf(input);
    const form = doc.getForm();
    const original = new Map(formModels(form).map(field => [field.name, field]));
    if (original.size + plan.fields.length > fieldLimit) throw new Error("This PDF exceeds the form field limit.");
    let font;
    const textFont = async () => {
        if (!font) {
            doc.registerFontkit(globalThis.fontkit);
            font = await doc.embedFont(await fontBytes(), { subset: false });
        }
        return font;
    };
    for (const spec of plan.fields) {
        if (form.getFieldMaybe(spec.name)) throw new Error("That field name is already in use.");
        const page = doc.getPage(spec.page - 1);
        const place = widgetPlacement(page, spec.rect);
        if (spec.kind === "Signature") {
            addSignature(doc, form, page, spec, place.rectangle);
            continue;
        }
        const field = spec.kind === "Text" ? form.createTextField(spec.name)
            : spec.kind === "Check" ? form.createCheckBox(spec.name)
            : spec.kind === "Dropdown" ? form.createDropdown(spec.name) : null;
        if (!field) throw new Error("Unsupported field type.");
        field.acroField.dict.set(key("TU"), p.PDFHexString.fromText(spec.label));
        if (spec.required) field.enableRequired();
        if (field instanceof p.PDFDropdown) field.setOptions(spec.options);
        if (field instanceof p.PDFTextField) field.setMaxLength(4000);
        field.addToPage(page, {
            x: place.x, y: place.y, width: place.width, height: place.height, rotate: p.degrees(place.angle),
            borderWidth: 0, textColor: p.rgb(0, 0, 0), backgroundColor: p.rgb(.93, .96, .99),
            ...(field instanceof p.PDFCheckBox ? {} : { font: await textFont() }),
        });
    }
    const models = new Map(formModels(form).map(model => [model.name, model]));
    const renderText = async (field, model, value) => {
        const embedded = await textFont();
        const display = model.kind === "Dropdown" ? model.labels[model.options.indexOf(value)] ?? value : value;
        const glyphs = new Set(embedded.getCharacterSet());
        if ([...display.replace(/[\t\r\n]/g, "")].some(char => !glyphs.has(char.codePointAt(0)))) {
            throw new Error("“" + model.label + "” contains a character outside the bundled font.");
        }
        if (field instanceof p.PDFTextField) {
            field.setText(value);
            field.updateAppearances(embedded);
        } else {
            if (value) field.acroField.setValues([p.PDFHexString.fromText(value)]);
            else field.clear();
            const getSelected = field.getSelected;
            // Display labels can differ from the machine value used for interchange.
            field.getSelected = () => value ? [display] : [];
            try { field.updateAppearances(embedded); } finally { field.getSelected = getSelected; }
        }
    };
    const edits = new Map(plan.edits);
    for (const [name, value] of edits) {
        const model = models.get(name);
        if (!model || model.readOnly || !["Text", "Check", "Radio", "Dropdown"].includes(model.kind)) {
            throw new Error("This field cannot be edited: " + name);
        }
        if (value === model.value) continue;
        const field = form.getField(name);
        if (field instanceof p.PDFCheckBox) {
            if (value === "true") field.check();
            else field.uncheck();
            field.defaultUpdateAppearances();
        } else if (field instanceof p.PDFRadioGroup) {
            if (value) field.select(value);
            else field.clear();
            field.defaultUpdateAppearances();
        } else await renderText(field, model, value);
    }
    for (const model of models.values()) {
        if (model.kind !== "Text" && model.kind !== "Dropdown") continue;
        const field = form.getField(model.name);
        if (field.acroField.getWidgets().some(widget => !widget.hasFlag(p.AnnotationFlags.Hidden) &&
            !widget.hasFlag(p.AnnotationFlags.Invisible) && !widget.AP()?.get(key("N")))) {
            await renderText(field, model, edits.get(model.name) ?? model.value);
        }
    }
    form.acroForm.dict.delete(key("NeedAppearances"));
    if (plan.flatten) {
        if ([...models.values()].some(model => model.kind === "Unsupported")) throw new Error("Some form fields cannot be flattened safely.");
        flattenForms(doc, form);
    }
    const result = await doc.save({ updateFieldAppearances: false });
    if (result.byteLength > resultLimit) throw new Error("The result exceeds 30 MiB.");
    const verify = await p.PDFDocument.load(result);
    if (verify.getPageCount() !== doc.getPageCount() || plan.flatten && verify.catalog.has(key("AcroForm"))) {
        throw new Error("Could not verify the exported PDF.");
    }
    return result;
}

if (typeof WorkerGlobalScope !== "undefined" && self instanceof WorkerGlobalScope) {
    self.onmessage = async ({ data }) => {
        try {
            if (data.plan) {
                const bytes = await applyFormPlan(data.bytes, data.plan, async () => {
                    const response = await fetch(new URL("vendor/NotoSans-Regular.ttf", import.meta.url));
                    if (!response.ok) throw new Error("Could not load the embedded form font.");
                    return response.arrayBuffer();
                });
                self.postMessage({ bytes }, [bytes.buffer]);
            } else self.postMessage({ inventory: await inspectFormPdf(data.bytes) });
        } catch (error) {
            self.postMessage({ error: error?.message?.length < 220 ? error.message : "Could not finish the form operation." });
        }
    };
}
