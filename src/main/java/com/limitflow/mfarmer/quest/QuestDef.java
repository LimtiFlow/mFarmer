package com.limitflow.mfarmer.quest;

import org.jetbrains.annotations.Nullable;

import java.util.List;

public record QuestDef(
        String id,
        QuestPeriod period,
        QuestType type,
        @Nullable String crop,
        int target,
        List<String> rewardCommands
) {
    public enum QuestPeriod { DAILY, WEEKLY }

    public enum QuestType { HARVEST, HARVEST_ANY, EARN }
}
