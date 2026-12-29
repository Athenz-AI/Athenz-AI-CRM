package ai.athenz.crm.agents;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import tools.jackson.databind.ObjectMapper;

class LocalModelTest {
    @Test void shortAudioChecksSkipInferenceWithoutSwallowingQuestions() {
        assertTrue(LiveConversation.quickReply("Hello, can you hear me?").contains("hear you"));
        assertNotNull(LiveConversation.quickReply("Hi!"));
        assertNotNull(LiveConversation.quickReply("Thanks."));
        assertNotNull(LiveConversation.quickReply("What services do you offer?"));
        assertNull(LiveConversation.quickReply("Hello, can you build my app?"));
        assertNull(LiveConversation.quickReply("Please stop."));
    }

    @Test void keepsTheCurrentQuestionAfterTheConversationHistory() {
        var prompt=new LocalModel().livePrompt(java.util.Map.of(
            "Previous exchange","Guest: I need a website.\nAssistant: What should visitors do?",
            "Latest guest","Book a table online."));
        assertTrue(prompt.contains("What should visitors do?"));
        assertTrue(prompt.endsWith("\"Book a table online.\""));
    }

    @Test void answersLegacyPilotQuestionsWithVerifiedStatus() {
        for(String question:java.util.List.of("What was AquaVerse AI?", "Tell me about Aqua Verse", "Any pond monitoring work?"))
            assertTrue(LiveConversation.portfolioReply(question).contains("pilot in development"));
        assertNull(LiveConversation.portfolioReply("Can you build a website?"));
    }

    @Test void rejectsInvalidOutputAndTracksTokens() {
        LocalModel model=new LocalModel();
        var json=new ObjectMapper();
        String good="{\"done\":true,\"eval_count\":4,\"prompt_eval_count\":6,\"response\":";
        for(String output:new String[]{"[]","{}","{\"draft\":12}","{\"draft\":\" \"}","{\"draft\":\"https://example.test\"}",
            "{\"draft\":\"ok\",\"tool\":\"send\"}","{\"draft\":\""+"a".repeat(3001)+"\"}"})
            assertThrows(IllegalArgumentException.class,()->model.parse(good+json.writeValueAsString(output)+"}"));
        String valid=good+json.writeValueAsString("{\"draft\":\"Hello\"}")+"}";
        assertEquals(new LocalModel.Output("Hello",10),model.parse(valid));
        assertThrows(IllegalArgumentException.class,()->model.parse(valid.replace("true","false")));
    }
}
