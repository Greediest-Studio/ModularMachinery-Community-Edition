package com.shiver.mmceu.api.recipe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class RecipeCommandContainer {
    public static final RecipeCommandContainer EMPTY =
            new RecipeCommandContainer(Collections.emptyList(), Collections.emptyList(), Collections.emptyList());

    public static final class ProcessingCommand {
        public final String command;
        public final int triggerTick;
        public final boolean repeatable;

        public ProcessingCommand(String command, int triggerTick, boolean repeatable) {
            this.command = Objects.requireNonNull(command).trim();
            if (this.command.isEmpty()) {
                throw new IllegalArgumentException("Empty recipe command");
            }
            if (triggerTick < 0) {
                throw new IllegalArgumentException("Negative command trigger tick");
            }
            this.triggerTick = triggerTick;
            this.repeatable = repeatable;
        }

        public boolean matchesTick(long elapsedTick) {
            if (elapsedTick <= 0) {
                return false;
            }
            if (triggerTick == 0) {
                return true;
            }
            return repeatable ? (elapsedTick % triggerTick == 0) : (elapsedTick == triggerTick);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof ProcessingCommand that)) {
                return false;
            }
            return triggerTick == that.triggerTick && repeatable == that.repeatable && command.equals(that.command);
        }

        @Override
        public int hashCode() {
            return Objects.hash(command, triggerTick, repeatable);
        }
    }

    public final List<String> startCommands;
    public final List<ProcessingCommand> processingCommands;
    public final List<String> finishCommands;

    public RecipeCommandContainer(
            List<String> startCommands, List<ProcessingCommand> processingCommands, List<String> finishCommands) {
        this.startCommands = freezeStrings(startCommands);
        List<ProcessingCommand> proc = new ArrayList<>();
        if (processingCommands != null) {
            for (ProcessingCommand cmd : processingCommands) {
                proc.add(Objects.requireNonNull(cmd));
            }
        }
        this.processingCommands = Collections.unmodifiableList(proc);
        this.finishCommands = freezeStrings(finishCommands);
    }

    private static List<String> freezeStrings(List<String> input) {
        if (input == null || input.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> copy = new ArrayList<>(input.size());
        for (String s : input) {
            String trimmed = Objects.requireNonNull(s).trim();
            if (!trimmed.isEmpty()) {
                copy.add(trimmed);
            }
        }
        return copy.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(copy);
    }

    public boolean isEmpty() {
        return startCommands.isEmpty() && processingCommands.isEmpty() && finishCommands.isEmpty();
    }

    public boolean hasProcessing() {
        return !processingCommands.isEmpty();
    }

    public List<String> processingCommandsAt(long elapsedTick) {
        if (processingCommands.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> due = null;
        for (ProcessingCommand cmd : processingCommands) {
            if (cmd.matchesTick(elapsedTick)) {
                if (due == null) {
                    due = new ArrayList<>(2);
                }
                due.add(cmd.command);
            }
        }
        return due == null ? Collections.emptyList() : due;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof RecipeCommandContainer that)) {
            return false;
        }
        return startCommands.equals(that.startCommands)
                && processingCommands.equals(that.processingCommands)
                && finishCommands.equals(that.finishCommands);
    }

    @Override
    public int hashCode() {
        return Objects.hash(startCommands, processingCommands, finishCommands);
    }

    public static final class Builder {
        private final List<String> start = new ArrayList<>();
        private final List<ProcessingCommand> processing = new ArrayList<>();
        private final List<String> finish = new ArrayList<>();

        public Builder addAll(RecipeCommandContainer other) {
            start.addAll(other.startCommands);
            processing.addAll(other.processingCommands);
            finish.addAll(other.finishCommands);
            return this;
        }

        public Builder addStart(String command) {
            start.add(command);
            return this;
        }

        public Builder addProcessing(String command) {
            return addProcessing(command, 0, false);
        }

        public Builder addProcessing(String command, int triggerTick, boolean repeatable) {
            processing.add(new ProcessingCommand(command, triggerTick, repeatable));
            return this;
        }

        public Builder addFinish(String command) {
            finish.add(command);
            return this;
        }

        public RecipeCommandContainer build() {
            if (start.isEmpty() && processing.isEmpty() && finish.isEmpty()) {
                return EMPTY;
            }
            return new RecipeCommandContainer(start, processing, finish);
        }
    }
}
