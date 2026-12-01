package app.folderenhancer.patch

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.SupportedAbi
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction

private const val HOOK = "Lapp/folderenhancer/android/CoverHooks;"
private const val ENTITY_INFO = "Lspotify/your_library/proto/YourLibraryDecoratedEntityOuterClass\$YourLibraryEntityInfo;"
private const val ANDROID = "http://schemas.android.com/apk/res/android"
private const val HOST = "Lcom/spotify/music/SpotifyMainActivity;"
private const val ARTWORK_VIEW = "Lcom/spotify/encoreconsumermobile/elements/artwork/ArtworkView;"

private val editorManifest = resourcePatch {
    execute {
        document("AndroidManifest.xml").use { manifest ->
            val applications = manifest.getElementsByTagName("application")
            if (applications.length != 1) throw PatchException("Expected one Spotify application.")
            val activity = manifest.createElement("activity")
            activity.setAttributeNS(ANDROID, "android:name", "app.folderenhancer.android.CoverEditor")
            activity.setAttributeNS(ANDROID, "android:exported", "false")
            activity.setAttributeNS(ANDROID, "android:excludeFromRecents", "true")
            activity.setAttributeNS(ANDROID, "android:enableOnBackInvokedCallback", "true")
            activity.setAttributeNS(ANDROID, "android:configChanges", "orientation|screenSize")
            activity.setAttributeNS(ANDROID, "android:theme", "@android:style/Theme.Material.Dialog.NoActionBar")
            applications.item(0).appendChild(activity)
        }
    }
}

val folderCoversPatch = bytecodePatch(
    name = "Folder covers",
    description = "Uses a local image for an individual playlist folder.",
    default = false,
) {
    dependsOn(editorManifest)
    compatibleWith(
        Compatibility(
            name = "Spotify",
            packageName = "com.spotify.music",
            apkFileType = ApkFileType.APK,
            targets = listOf(
                AppTarget(
                    version = "9.2.2.2593",
                    versionCodes = mapOf(SupportedAbi.ARM64_V8A to 148653799),
                    isExperimental = true,
                ),
            ),
        ),
    )
    extendWith("extensions/folder-covers.dex")

    execute {
        val mapper = mutableClassDefByOrNull("Lp/y0o1;")?.methods?.singleOrNull { method ->
            method.name == "c" && method.returnType == "Ljava/util/ArrayList;" &&
                method.parameterTypes.map(CharSequence::toString) == listOf(
                    "Lp/y0o1;", "Lspotify/your_library/esperanto/proto/YourLibraryResponse;",
                    "Z", "Z", "Z", "I",
                )
        } ?: throw PatchException("Spotify library mapper changed.")
        val instructions = mapper.implementation?.instructions
            ?: throw PatchException("Spotify library mapper has no implementation.")

        val folderIcon = instructions.indices.singleOrNull { index ->
            val op = instructions[index]
            op.opcode == Opcode.CONST && (op as? WideLiteralInstruction)?.wideLiteral == 0x7f0809b7L
        } ?: throw PatchException("Folder artwork resource was not found exactly once.")
        val folderId = instructions.indices.singleOrNull { index ->
            (instructions[index] as? ReferenceInstruction)?.reference.toString() ==
                "$ENTITY_INFO->getUri()Ljava/lang/String;" &&
                (instructions.getOrNull(index + 1) as? OneRegisterInstruction)?.registerA == 16
        } ?: throw PatchException("Folder entity URI was not found exactly once.")
        val call = instructions.getOrNull(folderIcon + 1) as? FiveRegisterInstruction
        val result = instructions.getOrNull(folderIcon + 2) as? OneRegisterInstruction
        val sink = instructions.getOrNull(folderIcon + 4) as? TwoRegisterInstruction
        val idResult = instructions.getOrNull(folderId + 1) as? OneRegisterInstruction
        if (folderId >= folderIcon || idResult?.opcode != Opcode.MOVE_RESULT_OBJECT || idResult.registerA != 16 ||
            call?.opcode != Opcode.INVOKE_STATIC || call.registerCount != 2 ||
            call.registerC != 6 || call.registerD != 4 ||
            (call as? ReferenceInstruction)?.reference.toString() !=
            "Lp/ztn;->p(Landroid/content/Context;I)Landroid/net/Uri;" ||
            result?.opcode != Opcode.MOVE_RESULT_OBJECT || result.registerA != 4 ||
            sink?.opcode != Opcode.MOVE_OBJECT_FROM16 || sink.registerA != 20 || sink.registerB != 4
        ) {
            throw PatchException("Folder artwork or stable URI registers changed.")
        }
        // Borrow the folder subtitle's boolean register and restore it before returning to Spotify.
        mapper.addInstructions(
            folderIcon + 3,
            """
            move-object/from16 v5, v16
            invoke-static {v6, v5, v4}, $HOOK->cover(Landroid/content/Context;Ljava/lang/String;Landroid/net/Uri;)Landroid/net/Uri;
            move-result-object v4
            const/4 v5, 0x0
            """.trimIndent(),
        )

        val rows = mutableClassDefByOrNull("Lp/kb7;")?.methods?.singleOrNull {
            it.name == "a" && it.returnType == "Lp/p97;" &&
                it.parameterTypes.map(CharSequence::toString) == listOf("Lp/cbq1;", "Z")
        } ?: throw PatchException("Spotify row artwork mapper changed.")
        val rowCode = rows.implementation?.instructions ?: throw PatchException("Artwork mapper has no body.")
        fun rowRef(index: Int) = (rowCode.getOrNull(index) as? ReferenceInstruction)?.reference.toString()
        val folderMosaic = rowCode.indices.singleOrNull { rowRef(it) == "spotify:mosaic-v2:" }
            ?: throw PatchException("Folder artwork branch moved.")
        val folderRequest = folderMosaic + 6
        val registers = rowCode.getOrNull(folderRequest) as? FiveRegisterInstruction
        if (folderMosaic != 88 || rows.implementation?.registerCount != 12 ||
            rowRef(0) != "Lp/cbq1;->d:Ljava/lang/String;" ||
            rowRef(folderRequest + 1) != "Lp/kb7;->d:Lp/zlg1;" ||
            rowRef(folderRequest) != "Lp/h87;-><init>(Ljava/lang/String;Lp/brf0;)V" ||
            registers?.opcode != Opcode.INVOKE_DIRECT || registers.registerCount != 3 ||
            registers.registerC != 10 || registers.registerD != 4 || registers.registerE != 5
        ) {
            throw PatchException("Folder artwork request registers changed.")
        }
        // Keep the stock fallback on the native request. Resolve the optional cover at draw time.
        rows.addInstructions(
            folderRequest + 1,
            """
            iget-object v7, p0, Lp/kb7;->a:Landroid/content/Context;
            invoke-static {v7, v8, v10, v4}, $HOOK->trackArtwork(Landroid/content/Context;Ljava/lang/String;Ljava/lang/Object;Ljava/lang/String;)V
            """.trimIndent(),
        )
        rows.addInstructions(1, "iget-object v8, p1, Lp/cbq1;->a:Ljava/lang/String;")

        val bridge = mutableClassDefByOrNull(HOOK) ?: throw PatchException("Extension was not loaded.")
        fun linkBridge(name: String, body: String) {
            val method = bridge.methods.singleOrNull { it.name == name }
                ?: throw PatchException("Missing extension bridge: $name.")
            method.addInstructions(0, body.trimIndent())
        }
        linkBridge("stockArtwork", """
            check-cast p0, Lp/h87;
            iget-object p0, p0, Lp/h87;->a:Ljava/lang/String;
            return-object p0
        """)
        linkBridge("createSignal", """
            const/4 v0, 0x0
            sget-object v1, Lp/ch11;->L0:Lp/ch11;
            invoke-static {v0, v1}, Lp/vho;->x(Ljava/lang/Object;Lp/f2d1;)Lp/u5u0;
            move-result-object v0
            return-object v0
        """)
        linkBridge("observeSignal", """
            check-cast p0, Lp/u5u0;
            invoke-virtual {p0}, Lp/u5u0;->getValue()Ljava/lang/Object;
            return-void
        """)
        linkBridge("writeSignal", """
            check-cast p0, Lp/u5u0;
            invoke-static {p1}, Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;
            move-result-object p1
            invoke-virtual {p0, p1}, Lp/u5u0;->setValue(Ljava/lang/Object;)V
            return-void
        """)
        linkBridge("artworkRequest", """
            check-cast p0, Lp/p97;
            invoke-virtual {p0}, Lp/p97;->a()Lp/h87;
            move-result-object p0
            return-object p0
        """)
        linkBridge("rebindArtworkView", """
            check-cast p0, $ARTWORK_VIEW
            check-cast p1, Lp/p97;
            invoke-virtual {p0, p1}, $ARTWORK_VIEW->g(Lp/p97;)V
            return-void
        """)

        // These are the stock image consumers, including list and grid composition.
        val readers = mapOf(
            ARTWORK_VIEW to setOf("g", "h"),
            "Lp/ear1;" to setOf("a"), "Lp/nl3;" to setOf("invoke"),
            "Lp/hzi;" to setOf("invokeSuspend"), "Lp/v88;" to setOf("invoke"),
            "Lp/rax0;" to setOf("invoke"), "Lp/fes;" to setOf("f"), "Lp/vfs;" to setOf("f"),
            "Lp/b301;" to setOf("invoke"), "Lp/mnb1;" to setOf("invoke"), "Lp/yqz;" to setOf("invoke"),
        )
        var linkedReaders = 0
        for ((owner, names) in readers) {
            val consumer = mutableClassDefByOrNull(owner) ?: throw PatchException("Artwork consumer changed.")
            for (method in consumer.methods.filter { it.name in names }) {
                val code = method.implementation?.instructions ?: continue
                for (index in code.indices.reversed()) {
                    val instruction = code[index] as? TwoRegisterInstruction ?: continue
                    if (instruction.opcode != Opcode.IGET_OBJECT ||
                        (instruction as? ReferenceInstruction)?.reference.toString() != "Lp/h87;->a:Ljava/lang/String;") continue
                    val source = instruction.registerB
                    val destination = instruction.registerA
                    method.replaceInstruction(index,
                        "invoke-static {v$source}, $HOOK->liveArtwork(Ljava/lang/Object;)Ljava/lang/String;")
                    method.addInstructions(index + 1, "move-result-object v$destination")
                    linkedReaders++
                }
            }
        }
        if (linkedReaders != 14) throw PatchException("Unexpected number of artwork reads: $linkedReaders.")
        val bindArtwork = mutableClassDefByOrNull(ARTWORK_VIEW)?.methods?.singleOrNull {
            it.name == "g" && it.returnType == "V" &&
                it.parameterTypes.map(CharSequence::toString) == listOf("Lp/p97;")
        } ?: throw PatchException("Native artwork binder changed.")
        bindArtwork.addInstructions(0,
            "invoke-static/range {p0 .. p1}, $HOOK->bindArtworkView(Landroid/view/View;Ljava/lang/Object;)V")

        val folderPage = mutableClassDefByOrNull("Lp/c230;")?.methods?.singleOrNull {
            it.name == "invoke" && it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Object;")
        } ?: throw PatchException("Folder page factory changed.")
        val pageCode = folderPage.implementation?.instructions ?: throw PatchException("Folder page has no body.")
        val pageFactory = pageCode.indices.singleOrNull {
            (pageCode[it] as? ReferenceInstruction)?.reference.toString() ==
                "Lp/g3t;-><init>(Lp/ev30;Lp/ziq;Lp/pfo0;Lp/h3t;)V"
        } ?: throw PatchException("Folder presenter construction changed.")
        val pageCall = pageCode[pageFactory] as? FiveRegisterInstruction
        if (pageFactory != 319 || pageCall?.registerD != 4 ||
            (pageCode[272] as? OneRegisterInstruction)?.registerA != 17) {
            throw PatchException("Folder page view or route registers changed.")
        }
        folderPage.addInstructions(pageFactory, """
            iget-object v5, v4, Lp/ev30;->c:Lp/kce1;
            invoke-virtual {v5}, Lp/kce1;->z()Ljava/lang/String;
            move-result-object v5
            move-object/from16 v6, v17
            invoke-static {v6, v5}, $HOOK->bindFolderPage(Landroid/view/View;Ljava/lang/String;)V
        """.trimIndent())

        val alternatePage = mutableClassDefByOrNull("Lp/yto1;")?.methods?.singleOrNull {
            it.name == "invoke" && it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Object;")
        } ?: throw PatchException("Alternate folder page factory changed.")
        val alternateCode = alternatePage.implementation?.instructions
            ?: throw PatchException("Alternate folder factory has no body.")
        val alternateFactory = alternateCode.indices.singleOrNull {
            (alternateCode[it] as? ReferenceInstruction)?.reference.toString() ==
                "Lp/g3t;-><init>(Lp/ev30;Lp/ziq;Lp/pfo0;Lp/x9u;)V"
        } ?: throw PatchException("Alternate folder presenter changed.")
        val alternateCall = alternateCode[alternateFactory] as? FiveRegisterInstruction
        if (alternateFactory != 183 || alternateCall?.registerD != 3 ||
            (alternateCode[130] as? OneRegisterInstruction)?.registerA != 16) {
            throw PatchException("Alternate folder view or route registers changed.")
        }
        alternatePage.addInstructions(alternateFactory, """
            iget-object v4, v3, Lp/ev30;->c:Lp/kce1;
            invoke-virtual {v4}, Lp/kce1;->z()Ljava/lang/String;
            move-result-object v4
            move-object/from16 v5, v16
            invoke-static {v5, v4}, $HOOK->bindFolderPage(Landroid/view/View;Ljava/lang/String;)V
        """.trimIndent())

        val scaffold = mutableClassDefByOrNull("Lp/hgs1;")?.methods?.singleOrNull {
            it.name == "f" && it.parameterTypes.map(CharSequence::toString) == listOf(
                "Lp/vpo0;", "Lp/uf50;", "Lp/uf50;", "Lp/uf50;", "Lp/uf50;", "I", "J", "J",
                "Lp/f7p1;", "Lp/wqi;", "Lp/tqk;", "I", "I",
            )
        } ?: throw PatchException("Folder scaffold API changed.")
        val scaffoldCode = scaffold.implementation?.instructions ?: throw PatchException("Scaffold has no body.")
        val surfaceCall = scaffoldCode.indices.singleOrNull {
            (scaffoldCode[it] as? ReferenceInstruction)?.reference.toString() ==
                "Lp/ncg1;->a(Lp/vpo0;Lp/pw91;JJFFLp/i7c;Lp/wqi;Lp/tqk;II)V"
        } ?: throw PatchException("Scaffold surface call changed.")
        val surfaceRange = scaffoldCode[surfaceCall] as? RegisterRangeInstruction
        val colorCopy = scaffoldCode.getOrNull(surfaceCall - 1) as? TwoRegisterInstruction
        if (surfaceCall != 294 || surfaceRange?.startRegister != 15 || surfaceRange.registerCount != 13 ||
            colorCopy?.opcode != Opcode.MOVE_WIDE_FROM16 || colorCopy.registerA != 17 || colorCopy.registerB != 11) {
            throw PatchException("Scaffold surface color registers changed.")
        }
        scaffold.addInstructions(surfaceCall + 1, "move-wide/from16 v17, v11")
        scaffold.addInstructions(surfaceCall, """
            sget-object v10, Landroidx/compose/ui/platform/AndroidCompositionLocals_androidKt;->f:Lp/krw;
            invoke-virtual {v1, v10}, Lp/so50;->k(Lp/h811;)Ljava/lang/Object;
            move-result-object v16
            check-cast v16, Landroid/view/View;
            invoke-static/range {v16 .. v18}, $HOOK->folderScaffoldColor(Landroid/view/View;J)J
            move-result-wide v17
            const/16 v16, 0x0
        """.trimIndent())

        val host = mutableClassDefByOrNull(HOST)?.methods?.singleOrNull {
            it.name == "onCreate" && it.parameterTypes.map(CharSequence::toString) == listOf("Landroid/os/Bundle;")
        } ?: throw PatchException("Spotify main activity changed.")
        val hostInstructions = host.implementation?.instructions ?: throw PatchException("Activity has no body.")
        val superCreate = hostInstructions.indices.singleOrNull {
            val op = hostInstructions[it]
            op.opcode == Opcode.INVOKE_SUPER &&
                (op as? ReferenceInstruction)?.reference.toString() == "Lp/obe1;->onCreate(Landroid/os/Bundle;)V"
        } ?: throw PatchException("Spotify activity lifecycle changed.")
        host.addInstructions(
            superCreate + 1,
            "invoke-static/range {p0 .. p0}, $HOOK->bindHost(Landroid/app/Activity;)V",
        )

        val menu = mutableClassDefByOrNull("Lp/t6x0;")?.methods?.singleOrNull {
            it.name == "b" && it.returnType == "Lp/ken;" &&
                it.parameterTypes.map(CharSequence::toString) == listOf("Lp/p6x0;", "Lp/n6x0;")
        } ?: throw PatchException("Spotify folder context menu changed.")
        val menuInstructions = menu.implementation?.instructions ?: throw PatchException("Menu has no body.")
        val id = menuInstructions.indices.singleOrNull {
            val op = menuInstructions[it]
            op.opcode == Opcode.IGET_OBJECT && (op as? ReferenceInstruction)?.reference.toString() ==
                "Lp/p6x0;->f:Ljava/lang/String;" && (op as? TwoRegisterInstruction)?.registerA == 10
        } ?: throw PatchException("Folder context menu URI changed.")
        val freeze = menuInstructions.indices.singleOrNull {
            (menuInstructions[it] as? ReferenceInstruction)?.reference.toString() ==
                "Lp/t9a;->h(Ljava/util/List;)Lp/abe0;"
        } ?: throw PatchException("Folder context menu list is unavailable.")
        val hasRename = menuInstructions.any { (it as? WideLiteralInstruction)?.wideLiteral == 0x7f130b09L }
        val nameField = classDefByOrNull("Lp/p6x0;")?.fields?.any {
            it.name == "g" && it.type == "Ljava/lang/String;"
        } == true
        val menuReturn = menuInstructions.getOrNull(freeze + 5) as? OneRegisterInstruction
        val constructor = menuInstructions.getOrNull(freeze + 4) as? FiveRegisterInstruction
        if (id >= freeze || !hasRename || !nameField ||
            menuInstructions.getOrNull(freeze + 1)?.opcode != Opcode.MOVE_RESULT_OBJECT ||
            menuInstructions.getOrNull(freeze + 2)?.opcode != Opcode.NEW_INSTANCE ||
            constructor?.opcode != Opcode.INVOKE_DIRECT || constructor.registerCount != 4 ||
            constructor.registerC != 1 || constructor.registerD != 6 ||
            (constructor as? ReferenceInstruction)?.reference.toString() != "Lp/ken;-><init>(Lp/ibn;Ljava/util/List;I)V" ||
            menuReturn?.opcode != Opcode.RETURN_OBJECT || menuReturn.registerA != 1
        ) {
            throw PatchException("Folder context menu anchors changed.")
        }
        // The presentation pipeline may rebuild the menu while keeping its original header (v6).
        menu.addInstructions(
            freeze + 5,
            """
            move-object/from16 v4, p1
            iget-object v4, v4, Lp/p6x0;->g:Ljava/lang/String;
            invoke-static {v6, v10, v4, v0}, $HOOK->rememberMenu(Ljava/lang/Object;Ljava/lang/String;Ljava/lang/String;Ljava/util/List;)V
            """.trimIndent(),
        )

        val presenter = mutableClassDefByOrNull("Lp/bfl;")?.methods?.singleOrNull {
            it.name == "invoke" && it.parameterTypes.map(CharSequence::toString) ==
                listOf("Ljava/lang/Object;", "Ljava/lang/Object;")
        } ?: throw PatchException("Spotify context-menu presenter changed.")
        val rendering = presenter.implementation?.instructions ?: throw PatchException("Presenter has no body.")
        val buildMenu = rendering.indices.singleOrNull {
            (rendering[it] as? ReferenceInstruction)?.reference.toString() ==
                "Lp/o9n;-><init>(Lp/ibn;Lp/u8;Lp/yrb1;Lkotlin/jvm/functions/Function0;" +
                    "Lkotlin/jvm/functions/Function0;Lp/ydn;Lp/ku91;)V"
        } ?: throw PatchException("Context-menu display state changed.")
        val buildCall = rendering[buildMenu] as? RegisterRangeInstruction
        val header = rendering.getOrNull(buildMenu - 16) as? TwoRegisterInstruction
        val dismiss = rendering.getOrNull(buildMenu - 5) as? TwoRegisterInstruction
        if (buildCall?.opcode != Opcode.INVOKE_DIRECT_RANGE || buildCall.startRegister != 5 ||
            buildCall.registerCount != 8 || header?.opcode != Opcode.IGET_OBJECT ||
            header.registerA != 6 || header.registerB != 3 ||
            (header as? ReferenceInstruction)?.reference.toString() != "Lp/ken;->a:Lp/ibn;" ||
            dismiss?.opcode != Opcode.IGET_OBJECT ||
            dismiss.registerA != 10 || dismiss.registerB != 0 ||
            (dismiss as? ReferenceInstruction)?.reference.toString() != "Lp/i9n;->d:Lkotlin/jvm/functions/Function0;"
        ) {
            throw PatchException("Context-menu presentation registers changed.")
        }
        presenter.addInstructions(
            buildMenu,
            """
            invoke-static {v6, v10}, $HOOK->presentMenu(Ljava/lang/Object;Lkotlin/jvm/functions/Function0;)Lkotlin/jvm/functions/Function0;
            move-result-object v10
            """.trimIndent(),
        )

        val library = mutableClassDefByOrNull("Lp/lwo;")?.methods?.singleOrNull {
            it.name == "apply" && it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Object;")
        } ?: throw PatchException("Spotify library display stream changed.")
        val stream = library.implementation?.instructions ?: throw PatchException("Display stream has no body.")
        val stockMapper = stream.indices.singleOrNull {
            val op = stream[it]
            op.opcode == Opcode.INVOKE_DIRECT && (op as? ReferenceInstruction)?.reference.toString() ==
                "Lp/adt;-><init>(Ljava/lang/Object;Ljava/lang/Object;B)V" &&
                (stream.getOrNull(it - 1) as? WideLiteralInstruction)?.wideLiteral == 24L
        } ?: throw PatchException("Spotify library snapshot mapper changed.")
        val mapCall = stream.getOrNull(stockMapper + 1) as? FiveRegisterInstruction
        if (mapCall?.opcode != Opcode.INVOKE_VIRTUAL || mapCall.registerCount != 2 ||
            mapCall.registerC != 0 || mapCall.registerD != 1 ||
            (mapCall as? ReferenceInstruction)?.reference.toString() != "Lio/reactivex/rxjava3/core/Observable;" +
            "->map(Lio/reactivex/rxjava3/functions/Function;)Lio/reactivex/rxjava3/core/Observable;"
        ) {
            throw PatchException("Spotify library snapshot registers changed.")
        }
        // Replay inside the display branch, before its existing pure mapper and after the source subscription.
        library.addInstructions(
            stockMapper + 1,
            """
            invoke-static {v0}, Lapp/folderenhancer/android/LibraryRefresh;->rebindOnCoverUpdate(Lio/reactivex/rxjava3/core/Observable;)Lio/reactivex/rxjava3/core/Observable;
            move-result-object v0
            """.trimIndent(),
        )
    }
}
