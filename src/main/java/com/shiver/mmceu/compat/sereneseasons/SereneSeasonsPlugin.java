package com.shiver.mmceu.compat.sereneseasons;

import static com.shiver.mmceu.compat.top.TopLang.loc;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.compat.magic.DetectorMagicBuffer;
import com.shiver.mmceu.compat.magic.MagicPlugin;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import java.util.Collections;
import sereneseasons.api.season.ISeasonState;
import sereneseasons.api.season.Season;
import sereneseasons.api.season.SeasonHelper;

public final class SereneSeasonsPlugin extends MagicPlugin {
    public SereneSeasonsPlugin() {
        super("sereneseasons");
    }

    @Override
    public void registerResources(com.shiver.mmceu.core.registry.ResourceTypeRegistry registry) {
        if (registry.ordinalOf(com.shiver.mmceu.compat.multichunk.CompatResourceTypes.SEASON) < 0) {
            registry.register(com.shiver.mmceu.compat.multichunk.CompatResourceTypes.SEASON);
        }
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        MagicResourceType type = com.shiver.mmceu.compat.multichunk.CompatResourceTypes.SEASON;
        HatchSpec.Builder spec = HatchSpec.builder("season_input")
                .role(HatchRole.INPUT)
                .fixedRole()
                .resource(type)
                .model("season_detector_hatch")
                .guiSchema(HatchGuiSchema.none())
                .behavior(StorageBehaviors.custom(type, () -> type.createBuffer(1L), com.shiver.mmceu.compat.magic.MagicBuffer.CODEC))
                .behavior(SeasonDetector::new);
        GroupInputBehavior.addTo(spec);
        registry.register(spec.build());
    }

    public static final class SeasonDetector extends Exchange {
        private boolean initialized;

        @Override
        public void onLoad(HatchContext ctx) {
            poll(ctx);
        }

        @Override
        public void onTick(HatchContext ctx) {
            if (ctx.world() == null || ctx.world().isRemote) {
                return;
            }
            if (!initialized || (ctx.currentTick() + ctx.pos().toLong()) % 20 == 0) {
                poll(ctx);
            }
        }

        @Override
        protected void exchange(HatchContext ctx, boolean input) {
            poll(ctx);
        }

        private void poll(HatchContext ctx) {
            if (ctx.world() == null || ctx.world().isRemote || !(buffer instanceof DetectorMagicBuffer detector)) {
                return;
            }
            initialized = true;
            ISeasonState state = SeasonHelper.getSeasonState(ctx.world());
            Season season = state == null ? null : state.getSeason();
            if (season == null) {
                detector.detect(Collections.emptyList());
            } else {
                detector.detect(Collections.singletonList(SeasonName.parse(season.name()).key()));
            }
        }
    }
}
