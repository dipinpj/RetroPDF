import * as p from "./vendor/pdf-lib.mjs";
const key = p.PDFName.of;
const get = (dict, name) => dict instanceof p.PDFDict ? dict.context.lookup(dict.get(key(name))) : undefined;
const name = obj => obj instanceof p.PDFName ? obj.asString().slice(1) : "";
const text = (dict, field) => get(dict, field)?.decodeText?.() || "";
const list = obj => obj instanceof p.PDFArray ? obj.asArray() : [];
const role = node => name(get(node, "S"));
function tags(root) {
    const found = [], seen = new Set();
    function visit(node, depth, parent, index) {
        if (!role(node) || depth > 24 || found.length >= 200 || seen.has(node)) return;
        seen.add(node);
        found.push({node, depth, parent, index});
        walk(get(node,"K"), depth + 1);
    }
    function walk(node, depth) {
        if (node instanceof p.PDFArray) {
            for(let i=0;i<Math.min(600,node.size()) && found.length<200;i++) visit(node.lookup(i),depth,node,i);
        } else visit(node,depth,null,0);
    }
    walk(get(root,"K"),0);
    return found;
}
function editable(doc) {
    return !doc.isEncrypted && !get(get(doc.catalog,"Perms"),"DocMDP") &&
        !doc.context.enumerateIndirectObjects().some(([,d])=>d instanceof p.PDFDict &&
            (name(get(d,"Type"))==="Sig" && d.has(key("ByteRange")) ||
                name(get(d,"FT"))==="Sig" && get(d,"V") && get(d,"V")!==p.PDFNull));
}
function inventory(doc, root, nodes) {
    const rows=[];
    const row=(type,label,value,page=null)=>rows.push({type,name:label,value,page});
    const ua=(label,value)=>row("Accessibility checks",label,value);
    const print=(label,value)=>row("PDF/X-4 checks",label,value);
    row("Publishing source",root?"tagged":"untagged",editable(doc)?"editable":"locked");
    nodes.forEach(({node,depth},id)=>row("Publishing tag","  ".repeat(depth)+role(node),text(node,"Alt").slice(0,500),id));
    ua("Document title",doc.getTitle()?.trim()?"Present":"Missing");
    const lang=text(doc.catalog,"Lang");
    ua("Document language",!lang?"Missing":/^[a-z]{2,8}(?:-[a-z]{4})?(?:-(?:[a-z]{2}|\d{3}))?(?:-(?:[a-z0-9]{5,8}|\d[a-z0-9]{3}))*$/i.test(lang)?"Present: "+lang.slice(0,63):"Unrecognized language tag");
    ua("Structure and parent tree",!root?"No tree found":get(root,"ParentTree")?"Both present. Verify associations and reading order.":"Parent tree missing");
    ua("Marked flag",get(get(doc.catalog,"MarkInfo"),"Marked")===p.PDFBool.True?"Present":"Missing");
    const figures=nodes.filter(it=>role(it.node)==="Figure");
    ua("Figure descriptions",figures.filter(it=>!text(it.node,"Alt").trim()).length+" missing out of "+figures.length+" Figure tags inspected");
    ua("Manual review","Check reading order, figure descriptions, artifacts, links, headings, tables, and screen reader behavior.");
    const intents=list(get(doc.catalog,"OutputIntents")).slice(0,20).map(it=>doc.context.lookup(it));
    print("Embedded PDF/X output intent",intents.some(it=>name(get(it,"S"))==="GTS_PDFX"&&get(it,"DestOutputProfile") instanceof p.PDFStream)?"Present. Confirm the profile with the print provider.":"Missing");
    print("Source restrictions",editable(doc)?"No encryption or signatures detected":"Encrypted or signed input");
    let boxes=0, missing=0, visited=0;
    const seen=new Set();
    function resources(node,depth) {
        if(!(node instanceof p.PDFDict)||seen.has(node)||depth>12||visited>=1500)return;
        seen.add(node);
        const fonts=get(node,"Font");
        if(fonts instanceof p.PDFDict)for(const ref of fonts.values()){
            if(visited++>=1500)return;
            const font=doc.context.lookup(ref), subtype=name(get(font,"Subtype")), child=list(get(font,"DescendantFonts"))[0];
            const fd=get(subtype==="Type0"&&child?doc.context.lookup(child):font,"FontDescriptor");
            if(subtype!=="Type3"&&!["FontFile","FontFile2","FontFile3"].some(key=>get(fd,key) instanceof p.PDFStream))missing++;
        }
        const objects=get(node,"XObject");
        if(objects instanceof p.PDFDict)for(const ref of objects.values()){
            if(visited++>=1500)return;
            const object=doc.context.lookup(ref);
            if(name(get(object?.dict,"Subtype"))==="Form")resources(get(object.dict,"Resources"),depth+1);
        }
    }
    const pages=doc.getPages().slice(0,100);
    for(const page of pages){
        if(page.node.has(key("TrimBox"))===page.node.has(key("ArtBox")))boxes++;
        resources(page.node.Resources(),0);
    }
    print("Page boxes",boxes+" of "+pages.length+" inspected pages have both or neither of TrimBox and ArtBox.");
    print("Font resources",missing+" unembedded font resources found on inspected pages and form objects.");
    print("Scope","Bounded to 100 pages and 1,500 resource visits. Verify containment, ink and printer conditions externally.");
    return rows;
}

function addSections(doc, decode) {
    if(get(doc.catalog,"StructTreeRoot")||get(get(doc.catalog,"MarkInfo"),"Marked")===p.PDFBool.True||doc.getPageCount()<1||doc.getPageCount()>100)
        throw new Error("Page-level tagging requires a simple untagged PDF of up to 100 pages.");
    const ctx=doc.context, root=ctx.obj({Type:"StructTreeRoot"}), rootRef=ctx.register(root);
    const document=ctx.obj({Type:"StructElem",S:"Document",P:rootRef}), docRef=ctx.register(document);
    const children=[], nums=[];
    for(const [i,page] of doc.getPages().entries()){
        const objects=get(page.node.Resources(),"XObject");
        if(page.node.Annots()?.size()||page.node.has(key("StructParents"))||
            objects instanceof p.PDFDict&&objects.values().some(r=>name(get(ctx.lookup(r)?.dict,"Subtype"))==="Form"))
            throw new Error("Page-level tagging cannot wrap annotations, Form XObjects, or already tagged content.");
        const before=page.node.get(key("Contents")), contents=get(page.node,"Contents");
        const streams=contents instanceof p.PDFArray?contents.asArray():before?[before]:[];
        if(streams.length>60)throw new Error("Page content has too many streams.");
        let remaining=2*1024*1024;
        for(const ref of streams){
            const stream=ctx.lookup(ref);
            if(get(stream?.dict,"DecodeParms"))throw new Error("Unsupported decode parameters.");
            const data=decode(stream,remaining);
            remaining-=data.length;
            if(/(?:^|\s)(?:BMC|BDC|EMC)(?:\s|$)/.test(new TextDecoder().decode(data)))
                throw new Error("Existing marked content needs manual tagging.");
        }
        const section=ctx.register(ctx.obj({Type:"StructElem",S:"Sect",P:docRef,Pg:page.ref,K:0}));
        page.node.set(key("Contents"),ctx.obj([ctx.register(ctx.stream("/Sect <</MCID 0>> BDC\n")),...streams,ctx.register(ctx.stream("\nEMC\n"))]));
        page.node.set(key("StructParents"),p.PDFNumber.of(i));
        children.push(section); nums.push(i,[section]);
    }
    document.set(key("K"),ctx.obj(children));
    root.set(key("K"),docRef);
    root.set(key("ParentTree"),ctx.register(ctx.obj({Nums:nums})));
    root.set(key("ParentTreeNextKey"),p.PDFNumber.of(children.length));
    doc.catalog.set(key("StructTreeRoot"),rootRef);
    const mark=get(doc.catalog,"MarkInfo")||ctx.obj({});
    mark.set(key("Marked"),p.PDFBool.True);
    doc.catalog.set(key("MarkInfo"),mark);
}

export async function publishingJob(doc, request, decode) {
    const root=get(doc.catalog,"StructTreeRoot"), nodes=tags(root);
    if(!request.edit)return {details:inventory(doc,root,nodes)};
    if(!editable(doc))throw new Error("Choose an unsigned and unlocked PDF.");
    const {operation,id,value}=request.edit;
    if(operation==="tag") addSections(doc,decode);
    else {
        const record=nodes[id];
        if(!record)throw new Error("The selected tag is unavailable.");
        if(operation==="alt"){
            if(role(record.node)!=="Figure"||value.length>500||/[\u0000-\u001f\ufffe\uffff]/.test(value))
                throw new Error("Choose a Figure tag and enter plain alternative text.");
            if(!value.trim())record.node.delete(key("Alt"));
            else record.node.set(key("Alt"),p.PDFHexString.fromText(value));
        } else {
            if(operation!=="up"&&operation!=="down")throw new Error("Unknown tag edit.");
            const at=record.index+(operation==="up"?-1:1), array=record.parent;
            if(!array||at<0||at>=array.size()||!role(array.lookup(at)))throw new Error("There is no neighboring tag at that position.");
            const first=array.get(record.index);
            array.set(record.index,array.get(at));
            array.set(at,first);
        }
    }
    const bytes=await doc.save({updateFieldAppearances:false});
    if(bytes.length>32*1024*1024)throw new Error("The result exceeds 32 MiB.");
    return {parts:[{name:"structure.pdf",bytes}]};
}
