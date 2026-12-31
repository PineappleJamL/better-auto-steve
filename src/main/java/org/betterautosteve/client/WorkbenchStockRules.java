package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 九格选材、工具复用和候选匹配由两种运行环境共享，实物由各自的核验回执提供。 */
abstract class WorkbenchStockRules implements SerialRecipePlan.StockRules {
    final Map<Integer,WorkbenchSelection> benches;
    private final List<Stack> backpack;

    WorkbenchStockRules(Map<Integer,WorkbenchSelection> benches,List<Stack> backpack){
        this.benches=benches;
        this.backpack=backpack;
    }

    @Override public List<SerialRecipePlan.Ingredient> ingredients(int recipeId){
        WorkbenchSelection recipe=benches.get(recipeId);if(recipe==null){return Collections.emptyList();}
        List<SerialRecipePlan.Ingredient> cells=new ArrayList<>();
        for(int cell=0;cell<recipe.grid.size();cell++){
            String required=recipe.grid.get(cell);
            if(required!=null){cells.add(new SerialRecipePlan.Ingredient(required,recipe.candidates.get(cell),recipe.reuses(cell,required)));}
        }
        return cells;
    }
    @Override public List<SerialRecipePlan.Ingredient> selectTools(int id,List<SerialRecipePlan.Ingredient> cells,
            long runs,Map<String,Long> available){
        return benches.get(id).selectTools(cells,runs,available,backpack,benches.values());
    }
    @Override public boolean matches(int recipeId,String required,String actual){
        WorkbenchSelection recipe=benches.get(recipeId);
        if(recipe==null){return required.equals(actual);}
        for(int cell=0;cell<recipe.grid.size();cell++){
            if(required.equals(recipe.grid.get(cell))&&WorkbenchTransaction.matchesIngredient(recipe.candidates.get(cell),actual)){return true;}
        }
        return false;
    }
    @Override public boolean reusable(int recipeId,String required,String actual){
        WorkbenchSelection recipe=benches.get(recipeId);if(recipe==null){return false;}
        for(int cell=0;cell<recipe.grid.size();cell++){
            if(required.equals(recipe.grid.get(cell))&&recipe.reuses(cell,actual)){return true;}
        }
        return false;
    }
}
